"""The recommender service (IR-03; FR-04; Decision 56, `recommender-sprint-specification.md` Part 3).

Three operations, called only by the backend:
- POST /refresh: encode the active careers the backend sends and hold the vectors in memory, tagged with the
  dataset version (G-a E1). The new set replaces the old one only once every vector is computed.
- POST /rank: project a profile, the student's own words (an aspiration, Decision 73), or the query the backend composed
  from everything the student confirmed (Decision 94 option 3) into the same space and rank the held careers by cosine
  similarity, ties by career_id; or rank them by closeness to careers the student marked Interested (`like`, option 4),
  each career taking its highest similarity to any of them. Refused with 409 until the service holds the version the
  backend expects (G-a E1).

Version 2 (Decision 94 option 2): a refresh may name the encoder's task labels, a document prefix put before every
career's text and a query prefix put before every text it ranks against, and may send each career's text whole
(`document`, composed by the backend from the enriched fields of option 1). A refresh that names neither is the sealed
method exactly (Decision 56): the prefixes are empty and the text is the encoded fields joined by one space.
- GET /health: the process is up, and which dataset version it holds, if any.

Personal data: a profile or an aspiration arrives in /rank and is never logged, stored or returned (DR-04, DR-08). Route
preferences are not part of any request, and an unknown field is refused (Decision 46(a)).
"""

import logging
import threading
from dataclasses import dataclass

from fastapi import FastAPI, HTTPException
from fastapi.responses import JSONResponse
from pydantic import BaseModel, ConfigDict, Field, field_validator, model_validator

from .embedder import Embedder, EncoderUnavailable, OllamaEmbedder, embed_in_batches
from .ranking import career_text, cosine, profile_text, rank_careers

log = logging.getLogger("recommender")


class Strict(BaseModel):
    model_config = ConfigDict(extra="forbid")


class Career(Strict):
    career_id: str = Field(min_length=1)
    title: str
    description: str
    required_skills: str
    related_fields: str
    document: str | None = None


class RefreshRequest(Strict):
    dataset_version: str = Field(min_length=1)
    encoder: str = Field(min_length=1)
    dimensions: int = Field(gt=0)
    encoded_fields: list[str] = Field(min_length=1)
    profile_fields: list[str] = Field(min_length=1)
    careers: list[Career] = Field(min_length=1)
    document_prefix: str = ""
    query_prefix: str = ""


class Profile(Strict):
    programme: str
    courses: list[str]
    declared_skills: list[str]
    interests: list[str]


class RankRequest(Strict):
    """Exactly one of: a profile, the student's own words (Decision 73), a composed query or careers to be like (Decision 94)."""
    dataset_version: str = Field(min_length=1)
    top_n: int = Field(gt=0)
    profile: Profile | None = None
    aspiration: str | None = None
    query: str | None = None
    like: list[str] | None = None

    @field_validator("aspiration", "query")
    @classmethod
    def text_not_blank(cls, value: str | None) -> str | None:
        if value is not None and not value.strip():
            raise ValueError("a text to rank against must not be blank")
        return value

    @field_validator("like")
    @classmethod
    def like_not_empty(cls, value: list[str] | None) -> list[str] | None:
        if value is not None and (not value or any(not cid.strip() for cid in value)):
            raise ValueError("like must name at least one career")
        return value

    @model_validator(mode="after")
    def one_input(self) -> "RankRequest":
        given = [x for x in (self.profile, self.aspiration, self.query, self.like) if x is not None]
        if len(given) != 1:
            raise ValueError("send one of a profile, an aspiration, a query or careers to be like")
        return self


@dataclass(frozen=True)
class Held:
    """What one refresh produced. Replaced whole, never edited, so a reader always sees one consistent set."""
    dataset_version: str
    encoder: str
    dimensions: int
    profile_fields: tuple[str, ...]
    career_ids: tuple[str, ...]
    vectors: tuple[tuple[float, ...], ...]
    query_prefix: str = ""


def create_app(embedder: Embedder) -> FastAPI:
    app = FastAPI(title="Career Guidance Recommender")
    state: dict[str, Held | None] = {"held": None}
    refreshing = threading.Lock()

    def check_dimensions(vectors: list[list[float]], dimensions: int, encoder: str) -> None:
        for vector in vectors:
            if len(vector) != dimensions:
                log.error("%s returned a %d-dimensional vector; the rule file says %d", encoder, len(vector), dimensions)
                raise HTTPException(status_code=503, detail="encoder unavailable")

    @app.get("/health")
    def health() -> dict[str, object]:
        held = state["held"]
        return {
            "status": "ok",
            "dataset_version": held.dataset_version if held else None,
            "careers": len(held.career_ids) if held else 0,
            "encoder": held.encoder if held else None,
        }

    @app.post("/refresh")
    def refresh(request: RefreshRequest) -> dict[str, object]:
        ids = [c.career_id for c in request.careers]
        if len(set(ids)) != len(ids):
            raise HTTPException(status_code=422, detail="duplicate career_id")
        unknown = [f for f in request.encoded_fields if f not in Career.model_fields or f == "career_id"]
        if "document" in request.encoded_fields and any(c.document is None for c in request.careers):
            raise HTTPException(status_code=422, detail="document is encoded but a career has none")
        if unknown:
            raise HTTPException(status_code=422, detail=f"cannot encode {unknown}")
        unknown = [f for f in request.profile_fields if f not in Profile.model_fields]
        if unknown:
            raise HTTPException(status_code=422, detail=f"no profile field {unknown}")
        # The document prefix is the encoder's task label (Decision 94 option 2); empty for the sealed method.
        texts = [request.document_prefix + career_text(c.model_dump(), request.encoded_fields) for c in request.careers]
        with refreshing:
            try:
                vectors = embed_in_batches(embedder, request.encoder, texts)
            except EncoderUnavailable as error:
                log.error("Refresh failed, previous careers kept: %s", error)
                raise HTTPException(status_code=503, detail="encoder unavailable") from None
            check_dimensions(vectors, request.dimensions, request.encoder)
            state["held"] = Held(request.dataset_version, request.encoder, request.dimensions,
                                 tuple(request.profile_fields), tuple(ids),
                                 tuple(tuple(v) for v in vectors), request.query_prefix)
        log.info("Refreshed: %d careers, dataset %s, encoder %s", len(ids), request.dataset_version, request.encoder)
        return {"dataset_version": request.dataset_version, "careers": len(ids)}

    # response_model=None: the 409 answers are returned as JSONResponse, flat, as the specification states.
    @app.post("/rank", response_model=None)
    def rank(request: RankRequest) -> dict[str, object] | JSONResponse:
        held = state["held"]
        if held is None:
            return JSONResponse(status_code=409, content={"detail": "not loaded", "held_version": None})
        if held.dataset_version != request.dataset_version:
            return JSONResponse(status_code=409,
                                content={"detail": "version mismatch", "held_version": held.dataset_version})
        if request.like is not None:
            return like(held, request)
        # The aspiration is embedded as the student wrote it, stripped; a profile as the sealed profile text (Decision 56); a
        # composed query as the backend wrote it. Each after the held query prefix, which is empty for the sealed method.
        if request.aspiration is not None:
            text = request.aspiration.strip()
        elif request.query is not None:
            text = request.query.strip()
        else:
            text = profile_text(request.profile.model_dump(), held.profile_fields)
        text = held.query_prefix + text
        try:
            [vector] = embedder.embed(held.encoder, [text])
        except EncoderUnavailable as error:
            log.error("Ranking failed: %s", error)
            raise HTTPException(status_code=503, detail="encoder unavailable") from None
        check_dimensions([vector], held.dimensions, held.encoder)
        sims = [cosine(vector, career_vector) for career_vector in held.vectors]
        ranked = rank_careers(held.career_ids, sims)[:request.top_n]
        return {
            "dataset_version": held.dataset_version,
            "results": [{"career_id": cid, "similarity": sim} for cid, sim in ranked],
        }

    def like(held: Held, request: RankRequest) -> dict[str, object]:
        """Every held career by its highest similarity to any career named, nearest first; nothing is embedded."""
        index = {cid: i for i, cid in enumerate(held.career_ids)}
        if any(cid not in index for cid in request.like):
            raise HTTPException(status_code=422, detail="like names a career that is not held")
        anchors = [held.vectors[index[cid]] for cid in dict.fromkeys(request.like)]
        sims = [max(cosine(anchor, vector) for anchor in anchors) for vector in held.vectors]
        ranked = rank_careers(held.career_ids, sims)[:request.top_n]
        return {
            "dataset_version": held.dataset_version,
            "results": [{"career_id": cid, "similarity": sim} for cid, sim in ranked],
        }

    return app


app = create_app(OllamaEmbedder.from_env())
