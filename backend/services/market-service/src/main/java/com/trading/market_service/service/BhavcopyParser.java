package com.trading.market_service.service;

import com.trading.market_service.exception.ImportFailedException;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Reads a bhavcopy CSV in either NSE format. Only equity series are kept. */
@Component
public class BhavcopyParser {

    public record Row(String isin, String symbol, BigDecimal open, BigDecimal high, BigDecimal low,
                      BigDecimal close, long volume) {
    }

    private record Columns(String date, String isin, String symbol, String series, String open, String high,
                           String low, String close, String volume, DateTimeFormatter dateFormat) {
    }

    private static final Columns UDIFF = new Columns("TradDt", "ISIN", "TckrSymb", "SctySrs", "OpnPric", "HghPric",
            "LwPric", "ClsPric", "TtlTradgVol", DateTimeFormatter.ISO_LOCAL_DATE);
    private static final Columns LEGACY = new Columns("TIMESTAMP", "ISIN", "SYMBOL", "SERIES", "OPEN", "HIGH",
            "LOW", "CLOSE", "TOTTRDQTY",
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("dd-MMM-yyyy")
                    .toFormatter(Locale.US));
    private static final Set<String> EQUITY_SERIES = Set.of("EQ", "BE", "BZ");

    private static final CSVFormat FORMAT = CSVFormat.DEFAULT.builder()
            .setHeader()
            .setSkipHeaderRecord(true)
            .setAllowMissingColumnNames(true)   // legacy files end every line with a comma
            .setTrim(true)
            .setIgnoreEmptyLines(true)
            .get();

    private final int minRows;

    public BhavcopyParser(@Value("${market.history.min-rows}") int minRows) {
        this.minRows = minRows;
    }

    public List<Row> parse(String csv, LocalDate expectedDate) {
        try (CSVParser parser = FORMAT.parse(new StringReader(csv))) {
            Columns columns = parser.getHeaderMap().containsKey("TckrSymb") ? UDIFF : LEGACY;
            List<Row> rows = new ArrayList<>();
            for (CSVRecord record : parser) {
                if (!EQUITY_SERIES.contains(record.get(columns.series()))) {
                    continue;
                }
                LocalDate date = LocalDate.parse(record.get(columns.date()), columns.dateFormat());
                if (!date.equals(expectedDate)) {
                    throw new ImportFailedException("Bhavcopy for " + expectedDate + " contains " + date);
                }
                rows.add(new Row(record.get(columns.isin()), record.get(columns.symbol()),
                        new BigDecimal(record.get(columns.open())), new BigDecimal(record.get(columns.high())),
                        new BigDecimal(record.get(columns.low())), new BigDecimal(record.get(columns.close())),
                        Long.parseLong(record.get(columns.volume()))));
            }
            if (rows.size() < minRows) {
                throw new ImportFailedException(
                        "Bhavcopy for " + expectedDate + " has only " + rows.size() + " equity rows");
            }
            return rows;
        } catch (IOException | UncheckedIOException | IllegalArgumentException | DateTimeParseException e) {
            throw new ImportFailedException("Bhavcopy for " + expectedDate + " is not readable", e);
        }
    }
}
