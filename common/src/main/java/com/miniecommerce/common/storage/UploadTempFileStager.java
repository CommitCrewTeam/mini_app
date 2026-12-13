package com.miniecommerce.common.storage;

import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;
import com.miniecommerce.common.hexagonal.adapter.Pojo.StagedFile;

import java.io.IOException;
import java.nio.file.Path;
import java.util.function.Function;

import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

/**
 * Blocking counterpart of {@link UploadTempFileStagerReactor} for servlet web adapters.
 * Stages a multipart upload into a StagedFile and hands it to the caller via factory;
 * the transport type stays in the web adapter.
 */
@Component
public class UploadTempFileStager {

    private final FileUtil fileUtil;

    public UploadTempFileStager(FileUtil fileUtil) {
        this.fileUtil = fileUtil;
    }

    public <C> C stage(MultipartFile file, String prefix, String suffix, Function<StagedFile, C> factory) {
        Path tmp = fileUtil.allocate(prefix, suffix);
        try {
            file.transferTo(tmp);
            return factory.apply(new StagedFile(file.getOriginalFilename(), fileUtil.size(tmp), tmp));
        } catch (IOException | RuntimeException error) {
            fileUtil.deleteQuietly(tmp);
            if (error instanceof AppException appException) {
                throw appException;
            }
            throw new AppException(ErrorCode.BAD_REQUEST, "Cannot read the uploaded file", error);
        }
    }
}
