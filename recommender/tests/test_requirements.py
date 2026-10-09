"""The service's runtime dependencies are exactly the three it started with (Decision 56, R1).

The recommender reproduces the sealed ranking with the standard library and the sealed script's own arithmetic, and
the ARM image stays small. A new runtime dependency is a decision, not an incidental edit: add it here on purpose,
with the stage that needed it named in its commit and flagged at its checkpoint (task 5.3 conventions).
"""

from pathlib import Path


def test_the_runtime_dependencies_are_the_three_the_service_started_with():
    lines = Path(__file__).resolve().parent.parent.joinpath("requirements.txt").read_text(encoding="utf-8").splitlines()
    names = {line.split("==")[0].split("[")[0].strip().lower() for line in lines if line.strip() and not line.startswith("#")}
    assert names == {"fastapi", "uvicorn", "pydantic"}, (
        "a runtime dependency was added or removed; no numpy, scikit-learn, sentence-transformers or torch belongs "
        "in this service (Decision 56, R1)")
