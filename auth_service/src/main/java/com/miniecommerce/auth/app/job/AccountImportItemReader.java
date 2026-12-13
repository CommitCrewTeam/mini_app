package com.miniecommerce.auth.app.job;

import java.io.BufferedReader;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.batch.item.ExecutionContext;
import org.springframework.batch.item.ItemReader;
import org.springframework.batch.item.ItemStream;
import org.springframework.batch.item.ItemStreamException;
import org.springframework.batch.item.file.transform.DelimitedLineTokenizer;

import com.miniecommerce.auth.domain.AccountImportPojo.AccountImportRow;

/**
 * Minimal reader for account imports. Supports .csv and .xlsx.
 *
 * <p>The first row is treated as a header. Columns: username, password, balance, active.
 */
public class AccountImportItemReader implements ItemReader<AccountImportRow>, ItemStream {

    private final DataFormatter formatter = new DataFormatter();
    private final DelimitedLineTokenizer csvTokenizer = new DelimitedLineTokenizer();
    private final Path inputFile;
    private final boolean csv;

    private Workbook workbook;
    private Sheet sheet;
    private BufferedReader csvInput;
    private int nextRow;

    public AccountImportItemReader(Path inputFile) {
        this.inputFile = inputFile;
        this.csv = inputFile.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".csv");
    }

    @Override
    public void open(ExecutionContext executionContext) {
        nextRow = 0;
        try {
            if (csv) {
                csvInput = Files.newBufferedReader(inputFile, StandardCharsets.UTF_8);
                csvInput.readLine(); // skip header
                return;
            }
            try (InputStream input = Files.newInputStream(inputFile)) {
                workbook = WorkbookFactory.create(input);
                sheet = workbook.getSheetAt(0);
                nextRow = sheet.getFirstRowNum() + 1;
            }
        } catch (Exception error) {
            throw new ItemStreamException("Cannot open account file: " + inputFile, error);
        }
    }

    @Override
    public AccountImportRow read() throws Exception {
        return csv ? readCsvRow() : readExcelRow();
    }

    private AccountImportRow readCsvRow() throws Exception {
        if (csvInput == null) {
            return null;
        }
        String line;
        while ((line = csvInput.readLine()) != null) {
            nextRow++;
            if (line.isBlank()) {
                continue;
            }
            String[] fields;
            try {
                fields = csvTokenizer.tokenize(line).getValues();
            } catch (Exception ignored) {
                continue; // malformed line: let the DB constraints speak for the rest
            }
            String username = at(fields, 0).trim();
            String password = at(fields, 1).trim();
            String balance = at(fields, 2);
            String active = at(fields, 3);
            if (username.isEmpty() && password.isEmpty() && balance.isBlank() && active.isBlank()) {
                continue;
            }
            return new AccountImportRow(nextRow, username, password, balance(balance), active(active));
        }
        return null;
    }

    private AccountImportRow readExcelRow() {
        if (sheet == null) {
            return null;
        }
        while (nextRow <= sheet.getLastRowNum()) {
            Row row = sheet.getRow(nextRow++);
            if (row == null) {
                continue;
            }
            String username = text(row, 0);
            String password = text(row, 1);
            if (username.isBlank()
                    && password.isBlank()
                    && text(row, 2).isBlank()
                    && text(row, 3).isBlank()) {
                continue;
            }
            return new AccountImportRow(nextRow, username, password, balance(row), active(row));
        }
        return null;
    }

    @Override
    public void update(ExecutionContext executionContext) {
        // No restart state: import jobs are prevented from restarting.
    }

    @Override
    public void close() {
        closeQuietly(csvInput);
        csvInput = null;
        if (workbook != null) {
            try {
                workbook.close();
            } catch (Exception ignored) {
                // Best-effort close; the step has already finished.
            } finally {
                workbook = null;
                sheet = null;
            }
        }
    }

    private static void closeQuietly(BufferedReader reader) {
        if (reader == null) {
            return;
        }
        try {
            reader.close();
        } catch (Exception ignored) {
            // Best-effort close.
        }
    }

    private String text(Row row, int column) {
        Cell cell = row.getCell(column);
        return cell == null ? "" : formatter.formatCellValue(cell).trim();
    }

    private long balance(Row row) {
        Cell cell = row.getCell(2);
        if (cell == null || cell.getCellType() == CellType.BLANK) {
            return 0L;
        }
        if (cell.getCellType() == CellType.NUMERIC) {
            return (long) cell.getNumericCellValue();
        }
        return balance(formatter.formatCellValue(cell));
    }

    private boolean active(Row row) {
        Cell cell = row.getCell(3);
        if (cell == null || cell.getCellType() == CellType.BLANK) {
            return true;
        }
        if (cell.getCellType() == CellType.BOOLEAN) {
            return cell.getBooleanCellValue();
        }
        if (cell.getCellType() == CellType.NUMERIC) {
            return cell.getNumericCellValue() != 0;
        }
        return active(formatter.formatCellValue(cell));
    }

    private static String at(String[] values, int index) {
        return index < values.length && values[index] != null ? values[index] : "";
    }

    private static long balance(String text) {
        String value = text.replace(",", "").trim();
        return value.isEmpty() ? 0L : Long.parseLong(value);
    }

    private static boolean active(String text) {
        String value = text.trim();
        return value.isEmpty()
                || "true".equalsIgnoreCase(value)
                || "1".equals(value)
                || "yes".equalsIgnoreCase(value);
    }
}
