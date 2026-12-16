package com.miniecommerce.debcred.app.service;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

import com.miniecommerce.common.storage.FileUtil;
import com.miniecommerce.debcred.app.command.ApproveBalanceUpdateCommand;
import com.miniecommerce.debcred.app.command.ImportBalanceUpdatesCommand;
import com.miniecommerce.debcred.app.job.ApprovalJob;
import com.miniecommerce.debcred.app.job.BalanceImportJob;
import com.miniecommerce.debcred.app.mapper.BalanceUpdateListMapper;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateEntryRepositoryPort;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateImportRepositoryPort;
import com.miniecommerce.debcred.domain.BalanceUpdateImport;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalResult;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Service routing only; approval processing is owned by the selected job.
 */
class BalanceUpdateApplicationServiceTest {
    @Test
    void routesPollApprovalToPollJob() {
        verifyMode("poll", false);
    }

    @Test
    void routesKafkaApprovalToKafkaJob() {
        verifyMode("kafka", false);
    }

    @Test
    void routesOutboxApprovalToOutboxJob() {
        verifyMode("outbox", false);
    }

    @Test
    void forwardsWarningConfirmationToSelectedJob() {
        verifyMode("poll", true);
    }

    @Test
    void deletesStagedFileWhenImportCannotBeSubmitted() {
        ApprovalJob poll = mock(ApprovalJob.class);
        when(poll.supportedMode()).thenReturn("poll");
        var imports = mock(BalanceUpdateImportRepositoryPort.class);
        when(imports.save(any(BalanceUpdateImport.class))).thenThrow(new IllegalStateException("db down"));
        var files = mock(FileUtil.class);
        var service = new BalanceUpdateApplicationService(imports,
                mock(BalanceUpdateEntryRepositoryPort.class), mock(BalanceImportJob.class),
                mock(com.miniecommerce.debcred.app.job.BalanceValidationJob.class),
                List.of(poll), mock(BalanceUpdateListMapper.class), files, "poll");
        var file = Path.of("staged.csv");

        assertThrows(IllegalStateException.class,
                () -> service.importFile(new ImportBalanceUpdatesCommand("input.csv", file)));
        verify(files).deleteQuietly(file);
    }

    private void verifyMode(String mode, boolean warningSkip) {
        ApprovalJob poll = mock(ApprovalJob.class);
        ApprovalJob kafka = mock(ApprovalJob.class);
        ApprovalJob outbox = mock(ApprovalJob.class);
        when(poll.supportedMode()).thenReturn("poll");
        when(kafka.supportedMode()).thenReturn("kafka");
        when(outbox.supportedMode()).thenReturn("outbox");
        var service = new BalanceUpdateApplicationService(mock(BalanceUpdateImportRepositoryPort.class),
                mock(BalanceUpdateEntryRepositoryPort.class), mock(BalanceImportJob.class),
                mock(com.miniecommerce.debcred.app.job.BalanceValidationJob.class),
                List.of(poll, kafka, outbox), mock(BalanceUpdateListMapper.class), mock(FileUtil.class), mode);
        var command = new ApproveBalanceUpdateCommand(10L, warningSkip);
        var result = new BalanceUpdateApprovalResult(10L, true, false, false, 0, 1, "queued");
        ApprovalJob selected = switch (mode) {
            case "poll" -> poll;
            case "kafka" -> kafka;
            case "outbox" -> outbox;
            default -> throw new IllegalArgumentException(mode);
        };
        when(selected.approve(command)).thenReturn(result);
        assertSame(result, service.approve(command));
        verify(selected).approve(command);
        for (var other : List.of(poll, kafka, outbox)) {
            if (other != selected) verify(other, never()).approve(any());
        }
    }
}
