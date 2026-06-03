package com.xiaofeng.loveassistant.Tool;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
public class PDFGenerationToolTest {

    @Test
    public void testGeneratePDF() {
        PDFGenerationTool tool = new PDFGenerationTool();
        String fileName = "恋爱宝典.pdf";
        String content = "《恋爱宝典》是由中迪禾邦影视传媒有限公司、上海丽画影视文化传媒有限公司出品，李诗怡执导，郭卫鹏编剧，孟智超、莫茜主演的电影 [3]。该片于2019年在中国大陆上映，是一部喜剧奇幻爱情电影";
        String result = tool.generatePDF(fileName, content);
        assertNotNull(result);
    }
}

