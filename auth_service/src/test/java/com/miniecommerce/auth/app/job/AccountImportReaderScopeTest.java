package com.miniecommerce.auth.app.job;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.scope.StepScope;
import org.springframework.batch.core.scope.context.StepSynchronizationManager;
import org.springframework.batch.item.ItemReader;
import org.springframework.batch.item.ItemStream;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import com.miniecommerce.auth.domain.AccountImportPojo.AccountImportRow;

class AccountImportReaderScopeTest {
    @TempDir
    Path directory;

    @Test
    void scopedReaderExposesStreamAndReadsUploadedFile() throws Exception {
        Path input = directory.resolve("accounts.csv");
        Files.writeString(input,
                "username,password,balance,active\ntestuser01,Test@123456,1000000,true\n");
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(StepScope.class);
            context.register(AccountImportBatchConfiguration.class);
            // Only instantiate the production reader; this test needs no database or Kafka.
            context.addBeanFactoryPostProcessor(factory -> {
                for (String name : factory.getBeanDefinitionNames()) {
                    factory.getBeanDefinition(name).setLazyInit(true);
                }
            });
            context.refresh();
            var parameters = new JobParametersBuilder()
                    .addString("inputFile", input.toString()).toJobParameters();
            var step = new StepExecution("import", new JobExecution(1L, parameters));
            StepSynchronizationManager.register(step);
            try {
                Object bean = context.getBean("accountImportReader");
                assertThat(bean).isInstanceOf(ItemStream.class);
                ItemStream stream = (ItemStream) bean;
                stream.open(step.getExecutionContext());
                try {
                    ItemReader<?> reader = (ItemReader<?>) bean;
                    assertThat(reader.read()).isEqualTo(
                            new AccountImportRow(1, "testuser01", "Test@123456", 1000000L, true));
                    assertThat(reader.read()).isNull();
                    stream.update(step.getExecutionContext());
                } finally {
                    stream.close();
                }
            } finally {
                StepSynchronizationManager.close();
            }
        }
    }
}
