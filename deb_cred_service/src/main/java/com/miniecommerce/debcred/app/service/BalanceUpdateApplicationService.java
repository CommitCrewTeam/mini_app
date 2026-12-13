package com.miniecommerce.debcred.app.service;

import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;
import com.miniecommerce.common.storage.FileUtil;
import com.miniecommerce.debcred.app.command.ApproveBalanceUpdateCommand;
import com.miniecommerce.debcred.app.command.ImportBalanceUpdatesCommand;
import com.miniecommerce.debcred.app.command.ListBalanceUpdatesCommand;
import com.miniecommerce.debcred.app.mapper.BalanceUpdateListMapper;
import com.miniecommerce.debcred.app.job.BalanceImportJob;
import com.miniecommerce.debcred.app.job.ApprovalJob;
import com.miniecommerce.debcred.app.port.inbound.BalanceUpdateUseCase;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateEntryRepositoryPort;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateImportRepositoryPort;
import com.miniecommerce.debcred.domain.BalanceUpdateEntry;
import com.miniecommerce.debcred.domain.BalanceUpdateImport;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalResult;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalSummary;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateDetail;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdatePage;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateStat;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BalanceUpdateApplicationService implements BalanceUpdateUseCase {
    private static final int MAX_PAGE_SIZE = 100;

    private final BalanceUpdateImportRepositoryPort imports;
    private final BalanceUpdateEntryRepositoryPort entries;
    private final BalanceImportJob importJob;
    private final ApprovalJob approvalJob;
    private final BalanceUpdateListMapper listMapper;
    private final FileUtil files;

    public BalanceUpdateApplicationService(
            BalanceUpdateImportRepositoryPort imports,
            BalanceUpdateEntryRepositoryPort entries,
            BalanceImportJob importJob,
            List<ApprovalJob> approvalJobs,
            BalanceUpdateListMapper listMapper,
            FileUtil files,
            @Value("${app.worker.mode:poll}") String workerMode) {
        this.imports = imports;
        this.entries = entries;
        this.importJob = importJob;
        this.listMapper = listMapper;
        this.files = files;
        this.approvalJob = approvalJobs.stream().filter(job -> job.supportedMode().equalsIgnoreCase(workerMode))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("Unsupported approval mode: " + workerMode));
    }

    /** Streams CSV staging and account validation through bounded Spring Batch chunks. */
    @Override
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public Long importFile(ImportBalanceUpdatesCommand command) {
        if (command.inputFile() == null) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Require an uploaded file");
        }
        try {
            BalanceUpdateImport balanceImport = imports.save(
                    BalanceUpdateImport.uploading(command.originalFilename()));
            importJob.submitImport(balanceImport.getId(), command.inputFile());
            return balanceImport.getId();
        } catch (RuntimeException error) {
            // The web adapter handed the staged file over; cleanup is the service's job now.
            files.deleteQuietly(command.inputFile());
            throw error;
        }
    }

    @Override
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public Long validate(Long importId) {
        if (importId == null || importId <= 0) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Require a positive importId");
        }
        if (!imports.claimForValidation(importId)) {
            throw new AppException(ErrorCode.CONFLICT, "Import cannot be validated");
        }
        importJob.submitValidation(importId);
        return importId;
    }

    @Override
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public BalanceUpdateApprovalResult approve(ApproveBalanceUpdateCommand command) {
        return approvalJob.approve(command);
    }

    @Override
    public BalanceUpdateDetail getDetail(Long importId, int page, int size) {
        if (importId == null || importId <= 0) {
            throw new AppException(ErrorCode.BAD_REQUEST,
                    "Require positive importId, page >= 0 and size between 1 and 100");
        }
        requirePage(page, size, "Require positive importId, page >= 0 and size between 1 and 100");
        BalanceUpdateImport header = requireImport(importId);
        List<BalanceUpdateEntry> content = entries.findPage(importId, page, size);
        long total = entries.countByImportId(importId);
        return new BalanceUpdateDetail(header, content, page, size, total, (total + size - 1) / size);
    }

    @Override
    public BalanceUpdateStat getStat(Long importId) {
        BalanceUpdateImport header = requireImport(importId);
        BalanceUpdateApprovalSummary summary = entries.summarizeStatuses(importId);
        return new BalanceUpdateStat(summary.totalEntries(), summary.invalidEntries(),
                summary.validEntries(), summary.warningEntries(), summary.queuedEntries(),
                header.getStatus(), header.getUploadFileName());
    }

    @Override
    public BalanceUpdatePage list(ListBalanceUpdatesCommand command) {
        requirePage(command.page(), command.size(),
                "Require page >= 0 and size between 1 and 100");
        var content = imports.findPage(command.filters(), command.page(), command.size()).stream()
                .map(listMapper::toListItem)
                .toList();
        long total = imports.count(command.filters());
        return BalanceUpdatePage.of(content, command.page(), command.size(), total);
    }

    private static void requirePage(int page, int size, String message) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new AppException(ErrorCode.BAD_REQUEST, message);
        }
    }

    private BalanceUpdateImport requireImport(Long importId) {
        return imports.findById(importId)
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Balance update import not found"));
    }

}
