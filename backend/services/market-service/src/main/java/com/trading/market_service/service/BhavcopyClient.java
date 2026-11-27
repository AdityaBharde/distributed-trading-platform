package com.trading.market_service.service;

import com.trading.market_service.exception.ImportFailedException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.zip.ZipInputStream;

/** Downloads one day's bhavcopy zip. NSE changed format in 2024, so both file names are tried. */
@Component
public class BhavcopyClient {

    private static final int MAX_CSV_BYTES = 20 * 1024 * 1024;   // a real file is under 1 MB

    private final RestClient http;
    private final String udiffUrl;
    private final String legacyUrl;

    public BhavcopyClient(RestClient.Builder builder,
                          @Value("${market.history.udiff-url}") String udiffUrl,
                          @Value("${market.history.legacy-url}") String legacyUrl,
                          @Value("${market.import.user-agent}") String userAgent) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(30));
        this.http = builder.requestFactory(factory).defaultHeader(HttpHeaders.USER_AGENT, userAgent).build();
        this.udiffUrl = udiffUrl;
        this.legacyUrl = legacyUrl;
    }

    /** The CSV text, or empty when NSE has no file for that date (holiday, or not published yet). */
    public Optional<String> download(LocalDate date) {
        List<String> templates = date.getYear() >= 2024 ? List.of(udiffUrl, legacyUrl) : List.of(legacyUrl, udiffUrl);
        for (String template : templates) {
            String url = fill(template, date);
            try {
                byte[] zip = http.get().uri(URI.create(url)).retrieve().body(byte[].class);
                return Optional.of(unzip(zip, url));
            } catch (HttpClientErrorException.NotFound e) {
                // try the other format
            } catch (RestClientException e) {
                throw new ImportFailedException("Could not download " + url, e);
            }
        }
        return Optional.empty();
    }

    static String fill(String template, LocalDate date) {
        String month = date.format(DateTimeFormatter.ofPattern("MMM", Locale.US)).toUpperCase(Locale.US);
        return template
                .replace("{yyyymmdd}", date.format(DateTimeFormatter.BASIC_ISO_DATE))
                .replace("{ddMONyyyy}", "%02d%s%d".formatted(date.getDayOfMonth(), month, date.getYear()))
                .replace("{yyyy}", String.valueOf(date.getYear()))
                .replace("{MON}", month);
    }

    /** Reads the first entry in memory; nothing from the archive is written to disk. */
    private static String unzip(byte[] zip, String url) {
        if (zip != null) {
            try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
                if (in.getNextEntry() != null) {
                    byte[] csv = in.readNBytes(MAX_CSV_BYTES + 1);
                    if (csv.length > 0 && csv.length <= MAX_CSV_BYTES) {
                        return new String(csv, StandardCharsets.UTF_8);
                    }
                }
            } catch (IOException e) {
                throw new ImportFailedException("Damaged zip from " + url, e);
            }
        }
        throw new ImportFailedException("Not a bhavcopy zip: " + url);
    }
}
