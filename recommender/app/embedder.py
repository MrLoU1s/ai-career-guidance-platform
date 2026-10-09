"""Turning text into vectors with the frozen encoder (Decision 56, R1).

The real embedder calls Ollama's POST /api/embed, the endpoint and defaults the sealed run used: the raw text, no
task prefix, Ollama's own normalisation. It uses only the standard library, so the service gains no dependency.
It is a protocol so that no test needs a running Ollama (AGENTS.md section 8): tests pass their own.
"""

import json
import os
import urllib.error
import urllib.request
from collections.abc import Sequence
from typing import Protocol

# The sealed run embedded 16 texts per request (eval_recommender.embed_batch); the live refresh does the same.
BATCH_SIZE = 16


class EncoderUnavailable(Exception):
    """The model server could not be reached, refused, or answered with something unusable."""


class Embedder(Protocol):
    def embed(self, model: str, texts: Sequence[str]) -> list[list[float]]:
        """One vector per input, in input order. Raises EncoderUnavailable."""
        ...


class OllamaEmbedder:
    def __init__(self, base_url: str, timeout_seconds: float = 120.0) -> None:
        self._url = base_url.rstrip("/") + "/api/embed"
        self._timeout = timeout_seconds

    @classmethod
    def from_env(cls) -> "OllamaEmbedder":
        # Compose sets OLLAMA_BASE_URL to the model server by service name; the default suits a local run.
        return cls(os.environ.get("OLLAMA_BASE_URL", "http://localhost:11434"))

    def embed(self, model: str, texts: Sequence[str]) -> list[list[float]]:
        body = json.dumps({"model": model, "input": list(texts)}).encode("utf-8")
        request = urllib.request.Request(self._url, data=body, headers={"Content-Type": "application/json"})
        try:
            with urllib.request.urlopen(request, timeout=self._timeout) as response:
                payload = json.loads(response.read().decode("utf-8"))
        except (urllib.error.URLError, TimeoutError, OSError, ValueError) as error:
            # The reason names the model and the failure, never the texts: they may be a student's profile.
            raise EncoderUnavailable(f"{model} did not answer: {type(error).__name__}") from error
        vectors = payload.get("embeddings") if isinstance(payload, dict) else None
        if not isinstance(vectors, list) or len(vectors) != len(texts):
            raise EncoderUnavailable(f"{model} returned an unusable answer")
        return vectors


def embed_in_batches(embedder: Embedder, model: str, texts: Sequence[str]) -> list[list[float]]:
    """eval_recommender.embed_batch: BATCH_SIZE texts per request, results in input order."""
    vectors: list[list[float]] = []
    for i in range(0, len(texts), BATCH_SIZE):
        vectors.extend(embedder.embed(model, texts[i:i + BATCH_SIZE]))
    return vectors
