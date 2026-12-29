package com.portafolio.services

import com.portafolio.dtos.BulkUploadRecord
import com.portafolio.dtos.BulkUploadRequest
import com.portafolio.dtos.BulkUploadValidationResponse
import com.portafolio.entities.ApplicationUser
import com.portafolio.repositories.WalletRepository
import com.portafolio.repositories.RelUserWalletRepository
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.springframework.stereotype.Service
import org.springframework.web.multipart.MultipartFile
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class AdminBulkUploadValidation(
    val token: String?,
    val expiresAt: String?,
    val validation: BulkUploadValidationResponse
)

data class AdminBulkUploadProcessRequest(val token: String)

private data class PendingBulkUpload(
    val actorId: Long,
    val companyId: Int,
    val request: BulkUploadRequest,
    val expiresAt: Instant
)

@Service
class AdminBulkUploadService(
    private val validationService: BulkUploadValidationService,
    private val bulkUploadService: BulkUploadService,
    private val walletRepository: WalletRepository,
    private val relUserWalletRepository: RelUserWalletRepository
) {
    private val excelReader = ExcelStreamingReader()
    private val pending = ConcurrentHashMap<String, PendingBulkUpload>()
    private val ttlSeconds = 15 * 60L

    fun validate(file: MultipartFile, walletId: Int, actor: ApplicationUser): AdminBulkUploadValidation {
        if (file.isEmpty) throw AdminApiException(400, "Selecciona un archivo Excel con información")
        if (file.size > 10 * 1024 * 1024) throw AdminApiException(400, "El archivo supera el límite de 10 MB")
        assertWalletAccess(walletId, actor)
        removeExpired()

        val request = BulkUploadRequest(walletId, parse(file))
        val validation = validationService.validateBulkUpload(request)
        if (!validation.isValid) return AdminBulkUploadValidation(null, null, validation)

        val token = UUID.randomUUID().toString()
        val expiresAt = Instant.now().plusSeconds(ttlSeconds)
        pending[token] = PendingBulkUpload(actor.applicationUserId, actor.companyId, request, expiresAt)
        return AdminBulkUploadValidation(token, expiresAt.toString(), validation)
    }

    fun process(token: String, authorization: String, actor: ApplicationUser): BulkUploadResult {
        if (token.isBlank()) throw AdminApiException(400, "La validación ya no es válida. Vuelve a validar el archivo")
        val upload = pending.remove(token)
            ?: throw AdminApiException(400, "La validación venció o ya fue utilizada. Vuelve a validar el archivo")
        if (upload.expiresAt.isBefore(Instant.now())) throw AdminApiException(400, "La validación venció. Vuelve a validar el archivo")
        if (upload.actorId != actor.applicationUserId || upload.companyId != actor.companyId) {
            throw AdminApiException(403, "Este cargue fue validado por otro usuario")
        }
        assertWalletAccess(upload.request.walletId, actor)
        val validation = validationService.validateBulkUpload(upload.request)
        if (!validation.isValid) throw AdminApiException(400, "Los datos dejaron de ser válidos. Vuelve a validar el archivo")
        return bulkUploadService.processBulkUpload(upload.request, authorization, actor.companyId)
    }

    fun template(): ByteArray {
        val headers = listOf(
            "codigo", "name", "last_name", "cellphone", "email", "address", "identification_number",
            "gender", "observation", "product_name", "product_quantity", "valor_servicio", "descuento",
            "valor_total", "cuota_inicial", "abono", "deuda", "nro_cuotas", "dias_cuota", "valor_cuota",
            "next_payment_date"
        )
        val example = listOf(
            "001", "Juan", "Perez", "3001234567", "juan@email.com", "Calle 123", "12345678", "m",
            "Cliente ejemplo", "Producto A|Producto B", "1|2", "100000", "5000", "95000", "20000",
            "10000", "65000", "3", "30", "21666.67", "01/15/2024"
        )
        XSSFWorkbook().use { workbook ->
            val sheet = workbook.createSheet("Cargue masivo")
            val header = sheet.createRow(0)
            val headerStyle = workbook.createCellStyle().apply {
                fillForegroundColor = org.apache.poi.ss.usermodel.IndexedColors.DARK_TEAL.index
                fillPattern = org.apache.poi.ss.usermodel.FillPatternType.SOLID_FOREGROUND
                setFont(workbook.createFont().apply { color = org.apache.poi.ss.usermodel.IndexedColors.WHITE.index; bold = true })
            }
            headers.forEachIndexed { index, value -> header.createCell(index).apply { setCellValue(value); cellStyle = headerStyle } }
            val row = sheet.createRow(1)
            example.forEachIndexed { index, value -> row.createCell(index).setCellValue(value) }
            headers.indices.forEach { sheet.setColumnWidth(it, if (it in listOf(5, 8, 9)) 6000 else 4200) }
            sheet.createFreezePane(0, 1)
            return ByteArrayOutputStream().use { output -> workbook.write(output); output.toByteArray() }
        }
    }

    private fun parse(file: MultipartFile): List<BulkUploadRecord> {
        val rows = try { file.inputStream.use { excelReader.readFirstSheet(it, 21) } }
        catch (error: Exception) { throw AdminApiException(400, "No fue posible leer el Excel: ${error.message}") }
        val header = rows.firstOrNull { it.rowNumber == 0 }
            ?: throw AdminApiException(400, "El archivo no tiene encabezados")
        if (header.highestColumn < 20) throw AdminApiException(400, "El archivo debe tener las 21 columnas de la plantilla")
        val dataRows = rows.filter { it.rowNumber > 0 && it.values.any { value -> value.isNotBlank() } }
        if (dataRows.isEmpty()) throw AdminApiException(400, "El archivo no contiene filas para procesar")
        return dataRows.map { row ->
            BulkUploadRecord(
                name = row[1], last_name = row[2], cellphone = row[3], email = row[4], address = row[5],
                identification_number = row[6], gender = row[7], observation = row[8], product_name = row[9],
                product_quantity = row[10], valor_servicio = number(row[11]), descuento = number(row[12]),
                valor_total = number(row[13]), cuota_inicial = number(row[14]), abono = number(row[15]),
                deuda = number(row[16]), nro_cuotas = number(row[17]).toInt(), dias_cuota = number(row[18]).toInt(),
                valor_cuota = number(row[19]), next_payment_date = row[20]
            )
        }
    }

    private fun assertWalletAccess(walletId: Int, actor: ApplicationUser) {
        val wallet = walletRepository.findById(walletId).orElseThrow { AdminApiException(404, "La cartera no existe") }
        if (wallet.company.companyId != actor.companyId || !wallet.active ||
            !relUserWalletRepository.existsByWalletIdAndApplicationUserId(walletId, actor.applicationUserId)) {
            throw AdminApiException(403, "La cartera no está asociada a tu usuario o está inactiva")
        }
    }

    private fun removeExpired() {
        val now = Instant.now()
        pending.entries.removeIf { it.value.expiresAt.isBefore(now) }
        if (pending.size > 100) pending.entries.sortedBy { it.value.expiresAt }.take(pending.size - 100).forEach { pending.remove(it.key) }
    }

    private fun number(value: String) = value.replace("$", "").replace(",", "").trim().toDoubleOrNull() ?: 0.0
}
