"""The service's three operations with a stubbed encoder: no test needs Ollama (AGENTS.md section 8)."""

import logging

import pytest
from fastapi.testclient import TestClient

from app.embedder import EncoderUnavailable
from app.main import create_app

ENCODED_FIELDS = ["title", "description", "required_skills", "related_fields"]
PROFILE_FIELDS = ["programme", "courses", "declared_skills", "interests"]
PROFILE = {"programme": "Bachelor of Laws", "courses": ["Contract Law"], "declared_skills": ["Writing"],
           "interests": ["courts"]}
PROFILE_TEXT = "Bachelor of Laws Contract Law Writing courts"


def career(cid: str) -> dict[str, str]:
    return {"career_id": cid, "title": f"T{cid}", "description": "d", "required_skills": "s", "related_fields": "f"}


def text_of(cid: str) -> str:
    return f"T{cid} d s f"


class StubEmbedder:
    """Returns a fixed vector per text; records every call so batching and inputs can be checked."""

    def __init__(self, vectors: dict[str, list[float]], fail: bool = False) -> None:
        self.vectors = vectors
        self.fail = fail
        self.calls: list[tuple[str, list[str]]] = []

    def embed(self, model, texts):
        self.calls.append((model, list(texts)))
        if self.fail:
            raise EncoderUnavailable(f"{model} did not answer: stub")
        return [self.vectors.get(t, [1.0, 0.0]) for t in texts]


def refresh_body(careers, version="0.2.0", dimensions=2):
    return {"dataset_version": version, "encoder": "nomic-embed-text", "dimensions": dimensions,
            "encoded_fields": ENCODED_FIELDS, "profile_fields": PROFILE_FIELDS, "careers": careers}


def rank_body(version="0.2.0", top_n=5, profile=None):
    return {"dataset_version": version, "top_n": top_n, "profile": profile or PROFILE}


@pytest.fixture
def stub():
    # The profile points along x; C001 is furthest from it, C002 and C004 tie, C003 is nearest.
    return StubEmbedder({
        PROFILE_TEXT: [1.0, 0.0],
        text_of("C001"): [0.0, 1.0],
        text_of("C002"): [0.6, 0.8],
        text_of("C003"): [1.0, 0.0],
        text_of("C004"): [0.6, 0.8],
    })


@pytest.fixture
def client(stub):
    return TestClient(create_app(stub))


def test_health_before_any_refresh_holds_nothing(client):
    assert client.get("/health").json() == {"status": "ok", "dataset_version": None, "careers": 0, "encoder": None}


def test_rank_is_refused_before_any_refresh(client, stub):
    """G-a E1, acceptance test 5: the service refuses to rank until it holds the expected version."""
    response = client.post("/rank", json=rank_body())
    assert response.status_code == 409
    assert response.json() == {"detail": "not loaded", "held_version": None}
    assert stub.calls == []  # nothing was embedded: the profile never reached the encoder


def test_rank_is_refused_when_another_version_is_held(client):
    assert client.post("/refresh", json=refresh_body([career("C001")], version="0.1.0")).status_code == 200
    response = client.post("/rank", json=rank_body(version="0.2.0"))
    assert response.status_code == 409
    assert response.json() == {"detail": "version mismatch", "held_version": "0.1.0"}


def test_refresh_then_rank_orders_by_similarity_with_ties_by_career_id(client):
    careers = [career(c) for c in ("C004", "C001", "C003", "C002")]
    assert client.post("/refresh", json=refresh_body(careers)).json() == {"dataset_version": "0.2.0", "careers": 4}
    assert client.get("/health").json() == {"status": "ok", "dataset_version": "0.2.0", "careers": 4,
                                             "encoder": "nomic-embed-text"}

    response = client.post("/rank", json=rank_body(top_n=3))

    assert response.status_code == 200
    body = response.json()
    assert body["dataset_version"] == "0.2.0"
    assert [r["career_id"] for r in body["results"]] == ["C003", "C002", "C004"]
    assert [round(r["similarity"], 12) for r in body["results"]] == [1.0, 0.6, 0.6]


def test_rank_returns_every_held_career_when_fewer_than_top_n(client):
    client.post("/refresh", json=refresh_body([career("C001"), career("C003")]))
    assert [r["career_id"] for r in client.post("/rank", json=rank_body(top_n=5)).json()["results"]] == ["C003", "C001"]


def test_the_same_request_ranks_identically_every_time(client):
    """G-a acceptance test 6: same profile, version and configuration, same ranking."""
    client.post("/refresh", json=refresh_body([career(c) for c in ("C001", "C002", "C003", "C004")]))
    first = client.post("/rank", json=rank_body()).json()
    assert all(client.post("/rank", json=rank_body()).json() == first for _ in range(3))


def test_careers_are_embedded_sixteen_at_a_time_as_in_the_sealed_run(client, stub):
    careers = [career(f"C{i:03d}") for i in range(1, 19)]
    client.post("/refresh", json=refresh_body(careers))
    assert [len(texts) for _, texts in stub.calls] == [16, 2]
    assert [t for _, texts in stub.calls for t in texts] == [text_of(f"C{i:03d}") for i in range(1, 19)]
    assert all(model == "nomic-embed-text" for model, _ in stub.calls)


def test_the_profile_is_embedded_as_the_sealed_profile_text(client, stub):
    client.post("/refresh", json=refresh_body([career("C001")]))
    stub.calls.clear()
    client.post("/rank", json=rank_body())
    assert stub.calls == [("nomic-embed-text", [PROFILE_TEXT])]


@pytest.mark.parametrize("extra", [{"personal_constraints": ["avoid-internship"]},
                                   {"route_preferences": ["avoid-exam"]}])
def test_a_route_preference_cannot_be_sent(client, extra):
    """Decision 46(a): preferences are never sent; an unknown field is refused, in the request or the profile."""
    client.post("/refresh", json=refresh_body([career("C001")]))
    assert client.post("/rank", json={**rank_body(), **extra}).status_code == 422
    assert client.post("/rank", json=rank_body(profile={**PROFILE, **extra})).status_code == 422


def test_a_failed_refresh_keeps_what_was_held(stub):
    client = TestClient(create_app(stub))
    client.post("/refresh", json=refresh_body([career("C001")], version="0.1.0"))
    stub.fail = True

    response = client.post("/refresh", json=refresh_body([career("C001"), career("C002")], version="0.2.0"))

    assert response.status_code == 503
    assert client.get("/health").json()["dataset_version"] == "0.1.0"
    assert client.get("/health").json()["careers"] == 1


def test_a_vector_of_the_wrong_width_is_an_unusable_answer_and_changes_nothing(client):
    response = client.post("/refresh", json=refresh_body([career("C001")], dimensions=768))
    assert response.status_code == 503
    assert client.get("/health").json()["dataset_version"] is None


def test_an_unavailable_encoder_while_ranking_is_a_503(stub):
    client = TestClient(create_app(stub))
    client.post("/refresh", json=refresh_body([career("C001")]))
    stub.fail = True
    assert client.post("/rank", json=rank_body()).status_code == 503


def test_a_refresh_with_duplicate_careers_is_refused(client):
    assert client.post("/refresh", json=refresh_body([career("C001"), career("C001")])).status_code == 422


def test_an_encoded_field_that_is_not_a_career_field_is_refused(client):
    body = refresh_body([career("C001")])
    body["encoded_fields"] = ["title", "entry_routes"]
    assert client.post("/refresh", json=body).status_code == 422


def test_no_profile_text_is_logged(client, caplog):
    """DR-04, DR-08: a profile is never logged, whether ranking succeeds or fails."""
    caplog.set_level(logging.DEBUG)
    client.post("/rank", json=rank_body())  # refused: not loaded
    client.post("/refresh", json=refresh_body([career("C001")]))
    client.post("/rank", json=rank_body())
    for secret in ("Bachelor of Laws", "Contract Law", "Writing", "courts"):
        assert secret not in caplog.text


# --- W3 Stage 3 (Decision 73): ranking against the student's own words --------------------------------------------

ASPIRATION = "I love wildlife and field study, and working with data"


def aspiration_body(version="0.2.0", top_n=5, aspiration=ASPIRATION):
    return {"dataset_version": version, "top_n": top_n, "aspiration": aspiration}


def test_an_aspiration_is_embedded_as_typed_and_ranked_like_a_profile(stub):
    stub.vectors[ASPIRATION] = [0.0, 1.0]  # points along y: C001 is nearest, C003 furthest
    client = TestClient(create_app(stub))
    client.post("/refresh", json=refresh_body([career(c) for c in ("C001", "C002", "C003", "C004")]))
    stub.calls.clear()
    body = client.post("/rank", json=aspiration_body()).json()
    assert stub.calls == [("nomic-embed-text", [ASPIRATION])]
    assert [r["career_id"] for r in body["results"]] == ["C001", "C002", "C004", "C003"]


@pytest.mark.parametrize("body", [
    {"dataset_version": "0.2.0", "top_n": 5},
    {"dataset_version": "0.2.0", "top_n": 5, "profile": PROFILE, "aspiration": ASPIRATION},
    {"dataset_version": "0.2.0", "top_n": 5, "aspiration": "   "},
    {"dataset_version": "0.2.0", "top_n": 5, "aspiration": ASPIRATION, "personal_constraints": ["avoid-exam"]},
])
def test_a_ranking_names_one_of_a_profile_or_an_aspiration_and_nothing_else(client, body):
    client.post("/refresh", json=refresh_body([career("C001")]))
    assert client.post("/rank", json=body).status_code == 422


def test_an_aspiration_ranking_is_refused_before_a_refresh_and_for_another_version(client):
    assert client.post("/rank", json=aspiration_body()).status_code == 409
    client.post("/refresh", json=refresh_body([career("C001")]))
    assert client.post("/rank", json=aspiration_body(version="9.9.9")).status_code == 409


def test_no_aspiration_text_is_logged(client, caplog):
    """DR-04, DR-08: what a student wrote about themselves is never logged."""
    caplog.set_level(logging.DEBUG)
    client.post("/refresh", json=refresh_body([career("C001")]))
    client.post("/rank", json=aspiration_body())
    assert "wildlife" not in caplog.text and "field study" not in caplog.text


# Version 2 (Decision 94 options 2 to 4): task labels, a composed query, careers to be like.

def v2_career(cid: str) -> dict[str, str]:
    return {**career(cid), "document": f"doc {cid}"}


def v2_refresh(careers):
    return {**refresh_body(careers), "encoded_fields": ["document"], "document_prefix": "search_document: ",
            "query_prefix": "search_query: "}


def test_v2_refresh_encodes_the_document_after_its_task_label(client, stub):
    assert client.post("/refresh", json=v2_refresh([v2_career("C001"), v2_career("C002")])).status_code == 200
    assert stub.calls == [("nomic-embed-text", ["search_document: doc C001", "search_document: doc C002"])]


def test_v2_refresh_without_a_document_for_every_career_is_refused(client):
    response = client.post("/refresh", json=v2_refresh([v2_career("C001"), career("C002")]))
    assert response.status_code == 422


def test_a_query_is_embedded_after_the_held_query_label(client, stub):
    stub.vectors.update({"search_document: doc C001": [0.0, 1.0], "search_document: doc C002": [1.0, 0.0],
                         "search_query: likes courts": [1.0, 0.0]})
    client.post("/refresh", json=v2_refresh([v2_career("C001"), v2_career("C002")]))
    response = client.post("/rank", json={"dataset_version": "0.2.0", "top_n": 2, "query": "  likes courts "})
    assert response.status_code == 200
    assert [r["career_id"] for r in response.json()["results"]] == ["C002", "C001"]
    assert stub.calls[-1] == ("nomic-embed-text", ["search_query: likes courts"])


def test_the_sealed_refresh_adds_no_label(client, stub):
    """A refresh that names no prefix is the sealed method: the profile text reaches the encoder exactly as before."""
    client.post("/refresh", json=refresh_body([career("C001")]))
    client.post("/rank", json=rank_body(top_n=1))
    assert stub.calls[-1] == ("nomic-embed-text", [PROFILE_TEXT])


def test_like_ranks_by_the_highest_similarity_to_any_named_career_and_embeds_nothing(client, stub):
    client.post("/refresh", json=refresh_body([career(c) for c in ("C001", "C002", "C003", "C004")]))
    calls = len(stub.calls)
    response = client.post("/rank", json={"dataset_version": "0.2.0", "top_n": 4, "like": ["C001"]})
    assert response.status_code == 200
    # C001 is itself; C002 and C004 tie (ids ascending); C003 is orthogonal to C001.
    assert [r["career_id"] for r in response.json()["results"]] == ["C001", "C002", "C004", "C003"]
    assert len(stub.calls) == calls


def test_like_naming_a_career_not_held_is_refused(client):
    client.post("/refresh", json=refresh_body([career("C001")]))
    response = client.post("/rank", json={"dataset_version": "0.2.0", "top_n": 1, "like": ["C999"]})
    assert response.status_code == 422


@pytest.mark.parametrize("extra", [{"query": "x", "aspiration": "y"}, {"like": ["C001"], "query": "x"}, {"like": []}, {"query": " "}])
def test_a_rank_request_needs_exactly_one_usable_input(client, extra):
    client.post("/refresh", json=refresh_body([career("C001")]))
    response = client.post("/rank", json={"dataset_version": "0.2.0", "top_n": 1, **extra})
    assert response.status_code == 422
