package com.miniecommerce.debcred.adapter.inbound.rest;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.miniecommerce.common.storage.FileUtil;
import com.miniecommerce.common.storage.UploadTempFileStager;
import com.miniecommerce.debcred.adapter.inbound.rest.utils.BalanceUpdateQueryParser;
import com.miniecommerce.debcred.app.command.ImportBalanceUpdatesCommand;
import com.miniecommerce.debcred.app.port.inbound.BalanceUpdateUseCase;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;

class BalanceUpdateControllerTest {
    @TempDir
    Path directory;

    @Test
    void acceptedUploadKeepsStagedFileForBackgroundReader() throws Exception {
        var useCase = mock(BalanceUpdateUseCase.class);
        when(useCase.importFile(any())).thenReturn(7L);
        var controller = new BalanceUpdateController(useCase,
                new UploadTempFileStager(new FileUtil(directory.toString())),
                mock(BalanceUpdateQueryParser.class));
        var content = "account_id,direction,amount,currency\n1,CREDIT,10,VND\n";
        controller.upload(new MockMultipartFile("file", "input.csv", "text/csv", content.getBytes()));
        var command = ArgumentCaptor.forClass(ImportBalanceUpdatesCommand.class);
        verify(useCase).importFile(command.capture());
        assertEquals(content, Files.readString(command.getValue().inputFile()));
    }
}
