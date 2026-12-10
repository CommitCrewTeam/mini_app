package com.miniecommerce.debcred.adapter.inbound.rest;

import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;
import com.miniecommerce.common.response.ApiResponse;
import com.miniecommerce.debcred.adapter.inbound.rest.dto.ApproveBalanceUpdateRequest;
import com.miniecommerce.debcred.adapter.inbound.rest.dto.BalanceUpdateFilterRequest;
import com.miniecommerce.debcred.adapter.inbound.rest.utils.BalanceUpdateCsvParser;
import com.miniecommerce.debcred.adapter.inbound.rest.utils.BalanceUpdateQueryParser;
import com.miniecommerce.debcred.app.command.ApproveBalanceUpdateCommand;
import com.miniecommerce.debcred.app.command.ImportBalanceUpdatesCommand;
import com.miniecommerce.debcred.app.command.ListBalanceUpdatesCommand;
import com.miniecommerce.debcred.app.port.inbound.BalanceUpdateUseCase;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalResult;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateDetail;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdatePage;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateStat;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/balance-updates")
public class BalanceUpdateController {
    private final BalanceUpdateUseCase useCase;
    private final BalanceUpdateCsvParser csvParser;
    private final BalanceUpdateQueryParser queryParser;

    public BalanceUpdateController(BalanceUpdateUseCase useCase, BalanceUpdateCsvParser csvParser,
            BalanceUpdateQueryParser queryParser) {
        this.useCase = useCase;
        this.csvParser = csvParser;
        this.queryParser = queryParser;
    }

    @PostMapping(value = "/imports", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Long> upload(@RequestPart("file") MultipartFile file) {
        try {
            ImportBalanceUpdatesCommand command =
                    new ImportBalanceUpdatesCommand(file.getOriginalFilename(), csvParser.parse(file.getBytes()));
            return ApiResponse.success(useCase.importFile(command), "Balance update import validated");
        } catch (IOException error) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Cannot read the uploaded file", error);
        }
    }

    @PostMapping("/imports/list")
    public ApiResponse<BalanceUpdatePage> list(@RequestBody BalanceUpdateFilterRequest request,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        ListBalanceUpdatesCommand command =
                new ListBalanceUpdatesCommand(queryParser.parse(request.filters()), page, size);
        return ApiResponse.success(useCase.list(command), "Balance update imports retrieved");
    }

    @GetMapping("/imports/{importId}")
    public ApiResponse<BalanceUpdateDetail> getDetail(@PathVariable Long importId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(useCase.getDetail(importId, page, size),
                "Balance update import details retrieved");
    }

    @GetMapping("/imports/{importId}/stat")
    public ApiResponse<BalanceUpdateStat> getStat(@PathVariable Long importId) {
        return ApiResponse.success(useCase.getStat(importId), "Balance update import stat retrieved");
    }

    @PostMapping("/imports/{importId}/approve")
    public ResponseEntity<ApiResponse<BalanceUpdateApprovalResult>> approve(@PathVariable Long importId,
            @RequestBody(required = false) ApproveBalanceUpdateRequest request) {
        boolean warningSkip = request != null && request.warningSkip();
        BalanceUpdateApprovalResult result =
                useCase.approve(new ApproveBalanceUpdateCommand(importId, warningSkip));
        if (result.applied()) {
            return ResponseEntity.ok(ApiResponse.success(result, "Balance updates queued"));
        }
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiResponse<>(false, "409", result.message(), result));
    }
}
