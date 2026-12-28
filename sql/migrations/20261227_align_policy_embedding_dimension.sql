BEGIN;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM policy_chunks WHERE embedding IS NOT NULL) THEN
        RAISE EXCEPTION 'Existing embeddings require re-embedding before changing vector dimension';
    END IF;
END $$;

DROP INDEX IF EXISTS idx_policy_chunks_embedding_hnsw;

ALTER TABLE policy_chunks
    ALTER COLUMN embedding TYPE vector(1024);

CREATE INDEX idx_policy_chunks_embedding_hnsw
    ON policy_chunks USING hnsw (embedding vector_cosine_ops);

COMMIT;
