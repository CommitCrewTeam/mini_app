package com.miniecommerce.auth.adapter.inbound.rest;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.UUID;

import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.miniecommerce.common.batch.BatchJobSubmitter;
import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;
import com.miniecommerce.common.response.ApiResponse;
import com.miniecommerce.common.storage.FileUtil;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/auth/accounts")
@RequiredArgsConstructor
public class AccountImportController {

    private final BatchJobSubmitter accountBatchJobSubmitter;
    private final Job accountImportJob;
    private final FileUtil fileUtil;

    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApiResponse<Long> importAccounts(@RequestParam("file") MultipartFile file) {
        Path input = fileUtil.allocate("accounts-", suffixOf(file.getOriginalFilename()));
        try {
            file.transferTo(input);
            JobExecution execution =
                    accountBatchJobSubmitter.submitJob(
                            accountImportJob,
                            new JobParametersBuilder()
                                    .addString("inputFile", input.toAbsolutePath().toString())
                                    .addString("runId", UUID.randomUUID().toString())
                                    .toJobParameters(),
                            () -> fileUtil.deleteQuietly(input));
            return ApiResponse.success(execution.getId(), "Account import submitted");
        } catch (AppException error) {
            fileUtil.deleteQuietly(input);
            throw error;
        } catch (IOException | RuntimeException error) {
            fileUtil.deleteQuietly(input);
            throw new AppException(ErrorCode.INTERNAL_ERROR, "Cannot import accounts", error);
        }
    }

    private static String suffixOf(String filename) {
        if (filename == null) {
            return ".xlsx";
        }
        String lower = filename.toLowerCase(Locale.ROOT);
        return lower.endsWith(".csv") ? ".csv" : ".xlsx";
    }
}
