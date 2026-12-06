package com.miniecommerce.order.app.command;

import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;

public record ApproveOrderBatchImportCommand(Long importId) {
    public ApproveOrderBatchImportCommand {
        if (importId == null || importId < 1) {
            throw new AppException(ErrorCode.BAD_REQUEST, "importId must be positive");
        }
    }
}
