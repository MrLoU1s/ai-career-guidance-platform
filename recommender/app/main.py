from fastapi import FastAPI

app = FastAPI(title="Career Guidance Recommender")


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "ok"}
