"""The sealed ranking algorithm, copied from the documentation repository's tools/eval_recommender.py as sealed at
tag task-5.1.b-eval-v1.0 (Decision 56, R1). The live ranking must reproduce the sealed rankings exactly, so these
functions are that script's own, not a re-derivation: plain Python floats and plain-Python sums, in the same order.
numpy would sum in a different order and could change the last bits, and the last bits decide a near-tie.

What is encoded comes from curation-rules.json through the backend's refresh request (recommender.encoded_fields
and recommender.profile_fields), never from this file. The sealed script hard-coded the same values.
"""

from collections.abc import Mapping, Sequence


def career_text(career: Mapping[str, str], encoded_fields: Sequence[str]) -> str:
    """eval_recommender.career_text: the encoded fields joined by one space."""
    return " ".join([career[field] for field in encoded_fields])


def profile_text(profile: Mapping[str, object], profile_fields: Sequence[str]) -> str:
    """eval_recommender.profile_text(profile, with_constraints=False).

    The programme is a string; every other field is a list joined by '; '. The parts are joined by one space and
    empty parts are skipped. Personal constraints are never encoded (Decision 46(a)): no field carries them here.
    """
    parts = []
    for field in profile_fields:
        value = profile[field]
        parts.append(value if isinstance(value, str) else "; ".join(value))
    return " ".join(p for p in parts if p)


def cosine(a: Sequence[float], b: Sequence[float]) -> float:
    """eval_recommender.cosine, unchanged."""
    dot = sum(x * y for x, y in zip(a, b))
    na = sum(x * x for x in a) ** 0.5
    nb = sum(y * y for y in b) ** 0.5
    return 0.0 if na == 0 or nb == 0 else dot / (na * nb)


def rank_careers(career_ids: Sequence[str], sims: Sequence[float]) -> list[tuple[str, float]]:
    """eval_recommender.rank_careers: descending similarity, ties broken by career_id ascending (G-a test 1).

    Returns each identifier with its similarity, which the sealed function dropped: the backend stores the score
    for evaluation (recommendation_items.similarity_score). The order is the sealed function's order exactly.
    """
    return sorted(zip(career_ids, sims), key=lambda x: (-x[1], x[0]))
