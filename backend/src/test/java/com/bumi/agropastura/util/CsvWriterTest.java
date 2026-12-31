package com.bumi.agropastura.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CsvWriterTest {

    @Test
    void cell_neutralizesFormulaInjectionPrefixesAndQuotesProperly() {
        assertEquals("", CsvWriter.cell(null));
        assertEquals("", CsvWriter.cell(""));
        assertEquals("safe", CsvWriter.cell("safe"));
        assertEquals("'=SUM(A1:A2)", CsvWriter.cell("=SUM(A1:A2)"));
        assertEquals("'+1+2", CsvWriter.cell("+1+2"));
        assertEquals("'-cmd", CsvWriter.cell("-cmd"));
        assertEquals("'@foo", CsvWriter.cell("@foo"));
        assertEquals("'\tindented", CsvWriter.cell("\tindented"));
        assertEquals("\"'\rcr\"", CsvWriter.cell("\rcr"));
        assertEquals("\"a,b\"", CsvWriter.cell("a,b"));
        assertEquals("\"a\"\"b\"", CsvWriter.cell("a\"b"));
    }
}
