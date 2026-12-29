package com.portafolio.services

import com.nhaarman.mockitokotlin2.mock
import com.portafolio.repositories.WalletRepository
import com.portafolio.repositories.RelUserWalletRepository
import org.apache.poi.ss.usermodel.WorkbookFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdminBulkUploadServiceTest {
    private val service = AdminBulkUploadService(
        mock<BulkUploadValidationService>(),
        mock<BulkUploadService>(),
        mock<WalletRepository>(),
        mock<RelUserWalletRepository>()
    )

    @Test
    fun `template contains the expected upload columns and example`() {
        val bytes = service.template()

        assertTrue(bytes.isNotEmpty())
        WorkbookFactory.create(bytes.inputStream()).use { workbook ->
            val sheet = workbook.getSheetAt(0)
            assertEquals(21, sheet.getRow(0).lastCellNum.toInt())
            assertEquals("codigo", sheet.getRow(0).getCell(0).stringCellValue)
            assertEquals("next_payment_date", sheet.getRow(0).getCell(20).stringCellValue)
            assertEquals("Juan", sheet.getRow(1).getCell(1).stringCellValue)
        }
    }
}
