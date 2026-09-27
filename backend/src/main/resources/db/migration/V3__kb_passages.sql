-- The knowledge-base passage store (Figure 4.8; IR-04). A derived load: the version-controlled
-- documents in datasets/knowledge-base are authoritative, and the importer rebuilds this table
-- from them. No foreign key points here or from here: grounding records name passages by
-- passage_key and knowledge-base version (G-e point 7), so re-chunking or removing a document
-- never cascades into stored conversations.
CREATE TABLE kb_passages (
    passage_id  bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- The chunker's own identifier, document_id#section-slug#chunk-index. Deterministic, so it is
    -- the same across re-imports and matches the sealed gold judgments; the surrogate key is not.
    passage_key varchar(300) NOT NULL UNIQUE,
    -- Which document a passage came from, for FR-08's document removal.
    document_id varchar(100) NOT NULL,
    source_text text         NOT NULL,
    -- Document title, category, kind, sources, licences, section, chunk index, kb_version (C6 point 8).
    provenance  jsonb        NOT NULL,
    -- nomic-embed-text's width. The importer checks it against curation-rules.json's
    -- evaluation.encoder.dimensions before writing, so the two cannot drift apart silently.
    embedding   vector(768)  NOT NULL
);

CREATE INDEX kb_passages_document_id ON kb_passages (document_id);

-- Cosine distance, the metric the retrieval configuration was frozen with (similarity_threshold.metric).
CREATE INDEX kb_passages_embedding ON kb_passages USING hnsw (embedding vector_cosine_ops);
