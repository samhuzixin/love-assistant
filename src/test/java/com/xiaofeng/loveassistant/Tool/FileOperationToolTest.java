package com.xiaofeng.loveassistant.Tool;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
public class FileOperationToolTest {

    @Test
    public void testReadFile() {
        FileOperationTool tool = new FileOperationTool();
        String fileName = "恋爱宝典.txt";
        String result = tool.readFile(fileName);
        System.out.println(result);
        assertNotNull(result);
    }

    @Test
    public void testWriteFile() {
        FileOperationTool tool = new FileOperationTool();
        String fileName = "恋爱宝典.txt";
        String content = "你爱我呀，我爱你，蜜雪冰城甜蜜蜜";
        String result = tool.writeFile(fileName, content);
        assertNotNull(result);
    }
}
