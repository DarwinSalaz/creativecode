package com.portafolio.services

import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class ExcelStreamingReaderTest {
    @Test
    fun `reads only requested columns from xlsx without loading workbook model`() {
        val bytes = workbookBytes {
            val header = createRow(0)
            (0 until 21).forEach { header.createCell(it).setCellValue("column-$it") }
            val row = createRow(1)
            row.createCell(1).setCellValue("Cliente")
            row.createCell(11).setCellValue(125000.0)
            row.createCell(20).setCellValue("12/15/2026")
        }

        val rows = ExcelStreamingReader().readFirstSheet(ByteArrayInputStream(bytes), 21)

        assertEquals(2, rows.size)
        assertEquals(20, rows.first().highestColumn)
        assertEquals("Cliente", rows[1][1])
        assertEquals("125000", rows[1][11])
        assertEquals("12/15/2026", rows[1][20])
    }

    @Test
    fun `rejects xlsx beyond configured row limit`() {
        val bytes = workbookBytes {
            createRow(0).createCell(0).setCellValue("header")
            createRow(3).createCell(0).setCellValue("too far")
        }

        try {
            ExcelStreamingReader(maxRows = 2).readFirstSheet(ByteArrayInputStream(bytes), 1)
            throw AssertionError("Expected row limit error")
        } catch (error: Exception) {
            assertTrue(error.message.orEmpty().contains("límite de 2 filas"))
        }
    }

    private fun workbookBytes(configure: org.apache.poi.ss.usermodel.Sheet.() -> Unit): ByteArray {
        val workbook = XSSFWorkbook()
        return try {
            workbook.createSheet("Carga").configure()
            val output = ByteArrayOutputStream()
            workbook.write(output)
            output.toByteArray()
        } finally {
            workbook.close()
        }
    }
}
