"""The copied sealed functions behave exactly as tools/eval_recommender.py does.

The expected strings below were printed by the sealed script itself (eval_recommender.profile_text and
career_text, run 2026-10-09 on the sealed profiles P21 and P26 and the real careers record C010), not written by
hand, so a change to the copy that alters a single character fails here.
"""

from app.ranking import career_text, cosine, profile_text, rank_careers

ENCODED_FIELDS = ["title", "description", "required_skills", "related_fields"]
PROFILE_FIELDS = ["programme", "courses", "declared_skills", "interests"]


def test_profile_text_matches_the_sealed_script_for_a_full_profile():
    p21 = {
        "programme": "Bachelor of Science in Mathematics",
        "courses": ["Calculus II", "Linear Algebra", "Probability and Statistics"],
        "declared_skills": ["Mathematics", "Complex Problem Solving", "Critical Thinking"],
        "interests": ["numbers and patterns", "solving technical problems", "research"],
    }
    assert profile_text(p21, PROFILE_FIELDS) == (
        "Bachelor of Science in Mathematics Calculus II; Linear Algebra; Probability and Statistics "
        "Mathematics; Complex Problem Solving; Critical Thinking numbers and patterns; "
        "solving technical problems; research")


def test_profile_text_skips_empty_parts_as_the_sealed_script_does():
    p26 = {"programme": "Bachelor of Laws", "courses": [], "declared_skills": ["Critical Thinking"], "interests": []}
    assert profile_text(p26, PROFILE_FIELDS) == "Bachelor of Laws Critical Thinking"


def test_career_text_matches_the_sealed_script():
    c010 = {
        "career_id": "C010",
        "title": "Advocate",
        "description": "Advises clients and represents them and their legal rights in criminal and civil cases, from "
                       "giving advice, through preparing documents and pleadings, to sometimes appearing in court on "
                       "their behalf.",
        "required_skills": "Speaking; Active Listening; Critical Thinking; Reading Comprehension; Writing",
        "related_fields": "Law",
    }
    assert career_text(c010, ENCODED_FIELDS) == (
        "Advocate Advises clients and represents them and their legal rights in criminal and civil cases, from "
        "giving advice, through preparing documents and pleadings, to sometimes appearing in court on their behalf. "
        "Speaking; Active Listening; Critical Thinking; Reading Comprehension; Writing Law")


def test_cosine_is_the_plain_python_formula():
    assert cosine([1.0, 0.0], [1.0, 0.0]) == 1.0
    assert cosine([1.0, 0.0], [0.0, 1.0]) == 0.0
    assert cosine([0.0, 0.0], [1.0, 0.0]) == 0.0  # a zero vector scores 0, as in the sealed script
    assert abs(cosine([3.0, 4.0], [4.0, 3.0]) - 24.0 / 25.0) < 1e-15


def test_ties_are_broken_by_career_id_ascending():
    """G-a acceptance test 1: descending similarity, then career_id ascending."""
    ranked = rank_careers(["C003", "C001", "C002", "C004"], [0.5, 0.9, 0.5, 0.7])
    assert [cid for cid, _ in ranked] == ["C001", "C004", "C002", "C003"]
    assert [sim for _, sim in ranked] == [0.9, 0.7, 0.5, 0.5]
