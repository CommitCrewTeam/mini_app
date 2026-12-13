package com.miniecommerce.order.app.command;

import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;

import java.nio.file.Path;
import java.util.Locale;

/**
 * Upload data handed from web adapter to use case.
 * File is a temp CSV path; original name is kept for display.
 */
public record ImportOrderBatchCommand(String originalFilename,
        long size,
        Path file) {

    public static final long MAX_SIZE = 20 * 1024 * 1024;

    public static ImportOrderBatchCommand create(String originalFilename, long size, Path file) {
        if (originalFilename == null || !originalFilename.toLowerCase(Locale.ROOT).endsWith(".csv")) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Upload a .csv file");
        }
        return new ImportOrderBatchCommand(originalFilename, size, file);
    }

    public ImportOrderBatchCommand {
        if (originalFilename == null || originalFilename.isBlank()) {
            throw new AppException(ErrorCode.BAD_REQUEST, "filename required");
        }
        if (size <= 0 || size > MAX_SIZE) {
            throw new AppException(ErrorCode.BAD_REQUEST, "file size must be 1.." + MAX_SIZE + " bytes");
        }
        if (file == null) {
            throw new AppException(ErrorCode.BAD_REQUEST, "uploaded file required");
        }
    }
}
