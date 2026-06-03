-- 1. 启用 pgvector 扩展（全库只需执行一次）
CREATE EXTENSION IF NOT EXISTS vector;

-- 2. 创建向量表（列名与类型必须与 Spring AI 内部约定一致）

CREATE TABLE IF NOT EXISTS public.vector_store (
                                                   id UUID PRIMARY KEY,
                                                   content TEXT,
                                                   metadata JSONB,
                                                   embedding vector(1024)  -- 维度必须与 builder.dimensions(1536) 严格一致
);

-- 3. 创建 HNSW 索引（对应 COSINE_DISTANCE 距离算法）
CREATE INDEX IF NOT EXISTS vector_store_embedding_idx
    ON public.vector_store USING hnsw (embedding vector_cosine_ops);