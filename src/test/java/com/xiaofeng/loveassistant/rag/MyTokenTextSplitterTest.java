package com.xiaofeng.loveassistant.rag;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.checkerframework.checker.units.qual.A;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
@Slf4j
@SpringBootTest
public class MyTokenTextSplitterTest {

    @Resource
    private MyTokenTextSplitter myTokenTextSplitter;


    @Autowired
    EtlLoader etlLoader;


    @Test
    void textSplitterTest() {

        List<Document> documents = etlLoader.loadMarkdowns();
        List<Document> documentSplit = myTokenTextSplitter.splitCustomized(documents);

        log.info(String.valueOf(documentSplit));




        return ;
    }


}