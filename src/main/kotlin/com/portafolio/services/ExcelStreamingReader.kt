package com.portafolio.services

import org.apache.poi.openxml4j.opc.OPCPackage
import org.apache.poi.openxml4j.util.ZipSecureFile
import org.apache.poi.ooxml.util.SAXHelper
import org.apache.poi.poifs.filesystem.FileMagic
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.ss.usermodel.WorkbookFactory
import org.apache.poi.ss.util.CellReference
import org.apache.poi.xssf.eventusermodel.XSSFReader
import org.apache.poi.xssf.eventusermodel.XSSFSheetXMLHandler
import org.apache.poi.xssf.usermodel.XSSFComment
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.Locale

data class StreamingExcelRow(
    val rowNumber: Int,
    val values: List<String>,
    val highestColumn: Int
) {
    operator fun get(column: Int): String = values.getOrElse(column) { "" }
}

private class StreamingSheetHandler(
    private val columns: Int,
    private val maxRows: Int,
    private val rows: MutableList<StreamingExcelRow>
) : XSSFSheetXMLHandler.SheetContentsHandler {
    private var values = mutableListOf<String>()
    private var highestColumn = -1

    override fun startRow(rowNum: Int) {
        if (rowNum > maxRows) {
            throw SAXException("El archivo supera el límite de $maxRows filas")
        }
        values = MutableList(columns) { "" }
        highestColumn = -1
    }

    override fun endRow(rowNum: Int) {
        if (rowNum == 0 || values.any { it.isNotBlank() }) {
            rows.add(StreamingExcelRow(rowNum, values.toList(), highestColumn))
        }
    }

    override fun cell(cellReference: String, formattedValue: String?, comment: XSSFComment?) {
        val column = CellReference(cellReference).col.toInt()
        highestColumn = maxOf(highestColumn, column)
        if (column < columns) {
            values[column] = formattedValue?.trim().orEmpty()
        }
    }
}

class ExcelStreamingReader(
    private val maxRows: Int = 5_000,
    private val maxFileBytes: Long = 10L * 1024L * 1024L
) {
    fun readFirstSheet(inputStream: InputStream, columns: Int): List<StreamingExcelRow> {
        require(columns > 0) { "La cantidad de columnas debe ser mayor que cero" }
        val temporaryFile = File.createTempFile("portfolio-bulk-upload-", ".excel")

        try {
            copyWithLimit(inputStream, temporaryFile)
            return when (detectFileType(temporaryFile)) {
                FileMagic.OOXML -> readXlsx(temporaryFile, columns)
                FileMagic.OLE2 -> readXls(temporaryFile, columns)
                else -> throw IllegalArgumentException("El archivo no es un Excel válido (.xlsx o .xls)")
            }
        } finally {
            temporaryFile.delete()
        }
    }

    private fun readXlsx(file: File, columns: Int): List<StreamingExcelRow> {
        // Prevent highly-compressed XML entries from exhausting the server while still allowing normal workbooks.
        ZipSecureFile.setMinInflateRatio(0.01)
        val rows = mutableListOf<StreamingExcelRow>()

        val pkg = OPCPackage.open(file)
        try {
            val reader = XSSFReader(pkg)
            val sheets = reader.sheetsData
            if (!sheets.hasNext()) {
                throw IllegalArgumentException("El archivo Excel no contiene hojas")
            }

            val sheet = sheets.next()
            try {
                val handler = StreamingSheetHandler(columns, maxRows, rows)
                val parser = SAXHelper.newXMLReader()
                parser.contentHandler = XSSFSheetXMLHandler(
                    reader.stylesTable,
                    reader.sharedStringsTable,
                    handler,
                    DataFormatter(Locale.US, true),
                    false
                )
                parser.parse(InputSource(sheet))
            } finally {
                sheet.close()
            }
        } finally {
            pkg.close()
        }

        return rows
    }

    private fun readXls(file: File, columns: Int): List<StreamingExcelRow> {
        if (file.length() > 2L * 1024L * 1024L) {
            throw IllegalArgumentException("Los archivos .xls no pueden superar 2 MB; guárdelo como .xlsx e intente nuevamente")
        }

        val formatter = DataFormatter(Locale.US, true)
        WorkbookFactory.create(file).use { workbook ->
            if (workbook.numberOfSheets == 0) {
                throw IllegalArgumentException("El archivo Excel no contiene hojas")
            }
            val sheet = workbook.getSheetAt(0)
            if (sheet.lastRowNum > maxRows) {
                throw IllegalArgumentException("El archivo supera el límite de $maxRows filas")
            }

            return (sheet.firstRowNum..sheet.lastRowNum).mapNotNull { rowNumber ->
                val row = sheet.getRow(rowNumber) ?: return@mapNotNull null
                val values = (0 until columns).map { formatter.formatCellValue(row.getCell(it)).trim() }
                if (rowNumber != 0 && values.all { it.isBlank() }) return@mapNotNull null
                StreamingExcelRow(rowNumber, values, row.lastCellNum.toInt() - 1)
            }
        }
    }

    private fun detectFileType(file: File): FileMagic {
        BufferedInputStream(FileInputStream(file)).use { input ->
            return FileMagic.valueOf(input)
        }
    }

    private fun copyWithLimit(inputStream: InputStream, target: File) {
        inputStream.use { source ->
            target.outputStream().buffered().use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0L
                while (true) {
                    val read = source.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > maxFileBytes) {
                        throw IllegalArgumentException("El archivo Excel no puede superar 10 MB")
                    }
                    output.write(buffer, 0, read)
                }
            }
        }
    }
}
