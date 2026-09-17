from fastapi import FastAPI

app = FastAPI(title="Ambatakam Recommender")


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "ok"}
