package io.sector7.bailey.app;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest
@Import(TestAiStubsConfiguration.class)
class BaileyApplicationTests {

    @Test
    void contextLoads() {
    }

}
