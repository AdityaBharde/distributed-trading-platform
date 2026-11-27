package com.trading.market_service.service;

import com.trading.market_service.exception.ImportFailedException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Both NSE formats, with header lines copied from real files. */
class BhavcopyParserTest {

    private static final LocalDate DATE = LocalDate.of(2024, 1, 2);

    private static final String UDIFF = """
            TradDt,BizDt,Sgmt,Src,FinInstrmTp,FinInstrmId,ISIN,TckrSymb,SctySrs,XpryDt,FininstrmActlXpryDt,StrkPric,OptnTp,FinInstrmNm,OpnPric,HghPric,LwPric,ClsPric,LastPric,PrvsClsgPric,UndrlygPric,SttlmPric,OpnIntrst,ChngInOpnIntrst,TtlTradgVol,TtlTrfVal,TtlNbOfTxsExctd,SsnId,NewBrdLotQty,Rmks,Rsvd01,Rsvd02,Rsvd03,Rsvd04,
            2024-01-02,2024-01-02,CM,NSE,STK,304,IN0020170067,SGBOCT25IV,GB,,,,,GOLD,6180.00,6422.91,6131.00,6422.91,6422.91,6131.00,,6422.91,,,23,142629.27,6,F1,1,,,,,
            2024-01-02,2024-01-02,CM,NSE,STK,13620,INE242C01024,ANANTRAJ,EQ,,,,,ANANT RAJ LIMITED,303.20,309.00,300.30,304.45,305.00,298.35,,304.45,,,2179168,665273419.60,28472,F1,1,,,,,
            """;

    private static final String LEGACY = """
            SYMBOL,SERIES,OPEN,HIGH,LOW,CLOSE,LAST,PREVCLOSE,TOTTRDQTY,TOTTRDVAL,TIMESTAMP,TOTALTRADES,ISIN,
            182D020524,TB,97.59,97.75,97.59,97.75,97.75,97.59,2300,224473,02-JAN-2024,2,IN002023Y326,
            20MICRONS,EQ,63.95,64.55,61.7,62.1,62.1,63.45,451601,28243290.25,02-JAN-2024,3724,INE144J01027,
            """;

    private final BhavcopyParser parser = new BhavcopyParser(1);

    @Test
    void readsTheNewFormatAndKeepsOnlyEquities() {
        assertThat(parser.parse(UDIFF, DATE)).singleElement().satisfies(row -> {
            assertThat(row.symbol()).isEqualTo("ANANTRAJ");
            assertThat(row.isin()).isEqualTo("INE242C01024");
            assertThat(row.close()).isEqualByComparingTo(new BigDecimal("304.45"));
            assertThat(row.volume()).isEqualTo(2179168);
        });
    }

    @Test
    void readsTheOldFormat() {
        assertThat(parser.parse(LEGACY, DATE)).singleElement().satisfies(row -> {
            assertThat(row.symbol()).isEqualTo("20MICRONS");
            assertThat(row.high()).isEqualByComparingTo(new BigDecimal("64.55"));
        });
    }

    @Test
    void rejectsAFileForAnotherDayAndAnErrorPage() {
        assertThatThrownBy(() -> parser.parse(LEGACY, DATE.plusDays(1))).isInstanceOf(ImportFailedException.class);
        assertThatThrownBy(() -> parser.parse("<html>blocked</html>", DATE)).isInstanceOf(ImportFailedException.class);
    }

    @Test
    void buildsBothUrlStyles() {
        assertThat(BhavcopyClient.fill("{yyyy}/{MON}/cm{ddMONyyyy}bhav.csv.zip", LocalDate.of(2022, 1, 3)))
                .isEqualTo("2022/JAN/cm03JAN2022bhav.csv.zip");
        assertThat(BhavcopyClient.fill("{yyyymmdd}", DATE)).isEqualTo("20240102");
    }
}
