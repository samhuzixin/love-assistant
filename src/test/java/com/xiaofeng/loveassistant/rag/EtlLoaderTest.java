package com.xiaofeng.loveassistant.rag;

import jakarta.annotation.Resource;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.ArrayList;
import java.util.List;

@SpringBootTest
class EtlLoaderTest {
    @Resource
    private EtlLoader loader;

    @Autowired
    VectorStore pgVectorVectorStore;

    @Test
    void testLoader() {
        List<Document> documents = loader.loadMarkdowns();
        // DashScope Embedding API 限制单次调用不超过10个文档，需分批添加
        int batchSize = 10;
        for (int i = 0; i < documents.size(); i += batchSize) {
            List<Document> batch = documents.subList(i, Math.min(i + batchSize, documents.size()));
            pgVectorVectorStore.add(batch);
        }
    }
}
