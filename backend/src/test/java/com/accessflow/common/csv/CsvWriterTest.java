package com.accessflow.common.csv;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CsvWriterTest {

    @Test
    void writesHeaderAndRowsWithCrlfLineEndings() {
        String csv = CsvWriter.write(List.of("name", "level"), List.of("a", "b"), row -> List.of(row, "READ"));

        assertThat(csv).isEqualTo("name,level\r\na,READ\r\nb,READ\r\n");
    }

    @Test
    void quotesFieldsContainingDelimitersQuotesOrNewlines() {
        assertThat(CsvWriter.escape("a,b")).isEqualTo("\"a,b\"");
        assertThat(CsvWriter.escape("say \"hi\"")).isEqualTo("\"say \"\"hi\"\"\"");
        assertThat(CsvWriter.escape("line1\nline2")).isEqualTo("\"line1\nline2\"");
        // the special character can be the very first one
        assertThat(CsvWriter.escape(",leading")).isEqualTo("\",leading\"");
        assertThat(CsvWriter.escape("\"quoted\" start")).isEqualTo("\"\"\"quoted\"\" start\"");
        assertThat(CsvWriter.escape("\nstarts with newline")).isEqualTo("\"\nstarts with newline\"");
        assertThat(CsvWriter.escape(null)).isEmpty();
        assertThat(CsvWriter.escape(42)).isEqualTo("42");
    }

    @ParameterizedTest
    @ValueSource(strings = {"=HYPERLINK(\"http://evil\")", "+1+1", "-2+3", "@SUM(A1:A2)", "\tcmd"})
    void neutralizesSpreadsheetFormulaInjection(String malicious) {
        assertThat(CsvWriter.neutralizeFormula(malicious)).startsWith("'").endsWith(malicious);
    }

    @Test
    void formulaNeutralizationHappensBeforeQuoting() {
        assertThat(CsvWriter.escape("=1,2")).isEqualTo("\"'=1,2\"");
    }

    @Test
    void ordinaryTextIsUntouched() {
        assertThat(CsvWriter.neutralizeFormula("Investigating INC-1234")).isEqualTo("Investigating INC-1234");
        assertThat(CsvWriter.neutralizeFormula("")).isEmpty();
    }
}
