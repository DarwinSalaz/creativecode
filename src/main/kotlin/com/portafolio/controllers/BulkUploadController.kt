package com.portafolio.controllers

import com.portafolio.dtos.*
import com.portafolio.repositories.ApplicationUserRepository
import com.portafolio.services.BulkUploadService
import com.portafolio.services.BulkUploadValidationService
import com.portafolio.services.ApplicationUserService
import com.portafolio.services.ExcelStreamingReader
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import org.springframework.web.multipart.MultipartFile
import org.apache.poi.ss.usermodel.*
import org.apache.poi.ss.usermodel.DateUtil
import java.text.SimpleDateFormat
import org.springframework.validation.annotation.Validated
import java.io.InputStream
import org.slf4j.LoggerFactory

@Validated
@RestController
@CrossOrigin(origins = ["*"], methods= [RequestMethod.GET, RequestMethod.POST, RequestMethod.PUT])
class BulkUploadController {

    private val log = LoggerFactory.getLogger(this::class.java)
    private val excelReader = ExcelStreamingReader()

    @Autowired
    lateinit var validationService: BulkUploadValidationService

    @Autowired
    lateinit var bulkUploadService: BulkUploadService

    @Autowired
    lateinit var applicationUserService: ApplicationUserService

    @Autowired
    lateinit var applicationUserRepository: ApplicationUserRepository

    @GetMapping("/bulk-upload/template")
    fun downloadTemplate(): ResponseEntity<Any> {
        return try {
            val headers = listOf(
                "codigo", "name", "last_name", "cellphone", "email", "address",
                "identification_number", "gender", "observation", "product_name",
                "product_quantity", "valor_servicio", "descuento", "valor_total",
                "cuota_inicial", "abono", "deuda", "nro_cuotas", "dias_cuota",
                "valor_cuota", "next_payment_date"
            )

            val exampleRow = listOf(
                "001", "Juan", "Pérez", "3001234567", "juan@email.com", "Calle 123",
                "12345678", "m", "Cliente ejemplo", "Producto A|Producto B",
                "1|2", "100000", "5000", "95000", "20000", "10000", "65000",
                "3", "30", "21666.67", "01/15/2024"
            )

            ResponseEntity.ok(mapOf(
                "message" to "Formato de archivo Excel requerido",
                "headers" to headers,
                "example" to exampleRow,
                "instructions" to listOf(
                    "El archivo debe tener exactamente 21 columnas",
                    "La primera fila debe contener los encabezados",
                    "Los productos múltiples se separan con |",
                    "Las cantidades deben corresponder al mismo orden de productos",
                    "Las fechas deben estar en formato MM/dd/yyyy",
                    "Los valores numéricos no deben tener formato de moneda"
                )
            ))
        } catch (e: Exception) {
            ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(mapOf("error" to "Error generando plantilla: ${e.message}"))
        }
    }

    @PostMapping("/bulk-upload/validate")
    fun validateFile(
        @RequestParam("file") file: MultipartFile,
        @RequestParam("wallet_id") walletId: Int,
        @RequestHeader("Authorization") authorization: String
    ): ResponseEntity<Any> {
        try {
            //val token = if (authorization.contains("Bearer")) authorization.split(" ")[1] else authorization
            //val username = applicationUserService.verifyToken(token)

            val records = parseExcelFile(file.inputStream)
            val request = BulkUploadRequest(walletId = walletId, records = records)
            val validation = validationService.validateBulkUpload(request)

            return ResponseEntity.ok(validation)

        } catch (e: Exception) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(mapOf("error" to "Error procesando archivo: ${e.message}"))
        }
    }

    @PostMapping("/bulk-upload/process")
    fun processBulkUpload(
        @RequestBody request: BulkUploadRequest,
        @RequestHeader("Authorization") authorization: String
    ): ResponseEntity<Any> {
        try {
            val token = if (authorization.contains("Bearer")) authorization.split(" ")[1] else authorization
            val applicationUsername : String = applicationUserService.verifyToken(token)
            val user = applicationUserRepository.findByUsername(applicationUsername)

            user ?: return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("UNAUTHORIZED")

            // Validar antes de procesar
            val validation = validationService.validateBulkUpload(request)
            if (!validation.isValid) {
                return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(mapOf("error" to "El archivo contiene errores de validación", "validation" to validation))
            }

            val result = bulkUploadService.processBulkUpload(request, authorization, user.companyId)
            return ResponseEntity.ok(result)

        } catch (e: Exception) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(mapOf("error" to "Error procesando cargue masivo: ${e.message}"))
        }
    }

    private fun parseExcelFile(inputStream: InputStream): List<BulkUploadRecord> {
        val rows = try {
            excelReader.readFirstSheet(inputStream, 21)
        } catch (e: Exception) {
            throw IllegalArgumentException("Error al leer el archivo Excel: ${e.message}")
        }
        val records = mutableListOf<BulkUploadRecord>()

        if (rows.none { it.rowNumber > 0 }) {
            throw IllegalArgumentException("El archivo Excel debe tener al menos una fila de datos además del header")
        }

        val headerRow = rows.firstOrNull { it.rowNumber == 0 }
        if (headerRow == null) {
            throw IllegalArgumentException("No se encontró fila de encabezados en el archivo Excel")
        }

        if (headerRow.highestColumn < 20) {
            throw IllegalArgumentException("El archivo Excel debe tener al menos 21 columnas. Encontradas: ${headerRow.highestColumn + 1}")
        }

        rows.filter { it.rowNumber > 0 }.forEach { row ->
            try {
                val record = BulkUploadRecord(
                    name = row[1],
                    last_name = row[2],
                    cellphone = row[3],
                    email = row[4],
                    address = row[5],
                    identification_number = row[6],
                    gender = row[7],
                    observation = row[8],
                    product_name = row[9],
                    product_quantity = row[10],
                    valor_servicio = parseNumber(row[11]),
                    descuento = parseNumber(row[12]),
                    valor_total = parseNumber(row[13]),
                    cuota_inicial = parseNumber(row[14]),
                    abono = parseNumber(row[15]),
                    deuda = parseNumber(row[16]),
                    nro_cuotas = parseNumber(row[17]).toInt(),
                    dias_cuota = parseNumber(row[18]).toInt(),
                    valor_cuota = parseNumber(row[19]),
                    next_payment_date = row[20]
                )
                records.add(record)
            } catch (e: Exception) {
                log.error("Error parsing row ${row.rowNumber + 1}: ${e.message}", e)
            }
        }
        return records
    }

    private fun parseNumber(value: String): Double = value
        .replace("$", "")
        .replace(",", "")
        .trim()
        .toDoubleOrNull() ?: 0.0

    private fun getCellValueAsString(cell: Cell?): String {
        if (cell == null) return ""

        return try {
            when (cell.cellType) {
                CellType.STRING -> cell.stringCellValue ?: ""
                CellType.NUMERIC -> {
                    // Detectar fechas en celdas numéricas de Excel y convertir a MM/dd/yyyy
                    if (DateUtil.isCellDateFormatted(cell)) {
                        val sdf = SimpleDateFormat("MM/dd/yyyy")
                        return sdf.format(cell.dateCellValue)
                    }
                    // Para números enteros, no mostrar decimales
                    val numValue = cell.numericCellValue
                    if (numValue == numValue.toLong().toDouble()) {
                        numValue.toLong().toString()
                    } else {
                        numValue.toString()
                    }
                }
                CellType.BOOLEAN -> cell.booleanCellValue.toString()
                CellType.FORMULA -> {
                    try {
                        // Si la celda de fórmula es fecha, formatear como fecha
                        if (DateUtil.isCellDateFormatted(cell)) {
                            val sdf = SimpleDateFormat("MM/dd/yyyy")
                            return sdf.format(cell.dateCellValue)
                        }
                        // Intentar obtener el valor como string primero
                        try {
                            cell.stringCellValue ?: ""
                        } catch (e: Exception) {
                            val numValue = cell.numericCellValue
                            if (numValue == numValue.toLong().toDouble()) {
                                numValue.toLong().toString()
                            } else {
                                numValue.toString()
                            }
                        }
                    } catch (e: Exception) {
                        log.warn("Error processing formula cell: ${e.message}")
                        ""
                    }
                }
                CellType.BLANK -> ""
                else -> {
                    log.warn("Unknown cell type: ${cell.cellType}")
                    ""
                }
            }
        } catch (e: Exception) {
            log.warn("Error getting cell value as string: ${e.message}")
            ""
        }
    }

    private fun getCellValueAsDouble(cell: Cell?): Double {
        if (cell == null) return 0.0

        return try {
            when (cell.cellType) {
                CellType.NUMERIC -> cell.numericCellValue
                CellType.STRING -> {
                    val stringValue = cell.stringCellValue?.trim()
                    if (stringValue.isNullOrEmpty()) {
                        0.0
                    } else {
                        stringValue.toDoubleOrNull() ?: 0.0
                    }
                }
                CellType.FORMULA -> {
                    try {
                        cell.numericCellValue
                    } catch (e: Exception) {
                        try {
                            val stringValue = cell.stringCellValue?.trim()
                            stringValue?.toDoubleOrNull() ?: 0.0
                        } catch (e2: Exception) {
                            log.warn("Error getting formula cell value as double: ${e2.message}")
                            0.0
                        }
                    }
                }
                CellType.BLANK -> 0.0
                else -> {
                    log.warn("Cannot convert cell type ${cell.cellType} to double")
                    0.0
                }
            }
        } catch (e: Exception) {
            log.warn("Error getting cell value as double: ${e.message}")
            0.0
        }
    }

    private fun getCellValueAsInt(cell: Cell?): Int {
        if (cell == null) return 0

        return try {
            when (cell.cellType) {
                CellType.NUMERIC -> cell.numericCellValue.toInt()
                CellType.STRING -> {
                    val stringValue = cell.stringCellValue?.trim()
                    if (stringValue.isNullOrEmpty()) {
                        0
                    } else {
                        stringValue.toIntOrNull() ?: 0
                    }
                }
                CellType.FORMULA -> {
                    try {
                        cell.numericCellValue.toInt()
                    } catch (e: Exception) {
                        try {
                            val stringValue = cell.stringCellValue?.trim()
                            stringValue?.toIntOrNull() ?: 0
                        } catch (e2: Exception) {
                            log.warn("Error getting formula cell value as int: ${e2.message}")
                            0
                        }
                    }
                }
                CellType.BLANK -> 0
                else -> {
                    log.warn("Cannot convert cell type ${cell.cellType} to int")
                    0
                }
            }
        } catch (e: Exception) {
            log.warn("Error getting cell value as int: ${e.message}")
            0
        }
    }

    private fun getCellValueAsLong(cell: Cell?): Long? {
        if (cell == null) return null

        return when (cell.cellType) {
            CellType.NUMERIC -> cell.numericCellValue.toLong()
            CellType.STRING -> cell.stringCellValue?.toLongOrNull()
            CellType.FORMULA -> {
                try {
                    cell.numericCellValue.toLong()
                } catch (e: Exception) {
                    cell.stringCellValue?.toLongOrNull()
                }
            }
            else -> null
        }
    }
}
