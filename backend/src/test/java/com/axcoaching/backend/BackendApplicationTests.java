package com.axcoaching.backend;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;
import com.axcoaching.backend.support.IsolatedMysqlInitializer;

@SpringBootTest
@Tag("mysql")
@ContextConfiguration(initializers = IsolatedMysqlInitializer.class)
class BackendApplicationTests {

	@Test
	void contextLoads() {
	}

}
