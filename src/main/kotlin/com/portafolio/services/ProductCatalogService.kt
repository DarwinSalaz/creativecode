package com.portafolio.services

import com.portafolio.dtos.*
import com.portafolio.entities.ApplicationUser
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.sql.ResultSet

@Service
class ProductCatalogService(private val jdbcTemplate: JdbcTemplate) {

    fun list(user: ApplicationUser): List<ProductCatalogResponse> {
        requireAdministrator(user)
        return jdbcTemplate.query(
            """SELECT catalog_id, name, description, value, cost, value_4_installments,
                      value_6_installments, value_8_installments, value_10_installments
               FROM product_catalogs WHERE company_id = ? AND active = TRUE ORDER BY name""",
            arrayOf(user.companyId)
        ) { rs, _ -> mapCatalog(rs, walletAssignments(rs.getLong("catalog_id"))) }
    }

    @Transactional
    fun create(user: ApplicationUser, request: ProductCatalogRequest): ProductCatalogResponse {
        requireAdministrator(user)
        validate(request)
        val catalogId = jdbcTemplate.queryForObject(
            """INSERT INTO product_catalogs(company_id, name, description, value, cost,
                       value_4_installments, value_6_installments, value_8_installments, value_10_installments)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING catalog_id""",
            arrayOf(user.companyId, request.name.trim(), request.description?.trim(), request.value, request.cost,
                request.value4Installments, request.value6Installments, request.value8Installments, request.value10Installments),
            Long::class.java
        )
        syncWallets(user, catalogId, request)
        return findOne(user, catalogId)
    }

    @Transactional
    fun update(user: ApplicationUser, catalogId: Long, request: ProductCatalogRequest): ProductCatalogResponse {
        requireAdministrator(user)
        validate(request)
        val changed = jdbcTemplate.update(
            """UPDATE product_catalogs SET name = ?, description = ?, value = ?, cost = ?,
                       value_4_installments = ?, value_6_installments = ?, value_8_installments = ?,
                       value_10_installments = ?, updated_at = now()
               WHERE catalog_id = ? AND company_id = ? AND active = TRUE""",
            request.name.trim(), request.description?.trim(), request.value, request.cost,
            request.value4Installments, request.value6Installments, request.value8Installments,
            request.value10Installments, catalogId, user.companyId
        )
        if (changed == 0) throw IllegalArgumentException("Producto de catálogo no encontrado")
        syncWallets(user, catalogId, request)
        return findOne(user, catalogId)
    }

    private fun syncWallets(user: ApplicationUser, catalogId: Long, request: ProductCatalogRequest) {
        val selectedWalletIds = request.wallets.map { it.walletId }.distinct()
        val validWalletIds = if (selectedWalletIds.isEmpty()) emptyList() else jdbcTemplate.queryForList(
            "SELECT wallet_id FROM wallets WHERE company_id = ? AND active = TRUE AND wallet_id IN (${selectedWalletIds.joinToString(",") { "?" }})",
            arrayOf(user.companyId, *selectedWalletIds.toTypedArray()), Int::class.java
        )
        if (validWalletIds.toSet() != selectedWalletIds.toSet()) {
            throw IllegalArgumentException("Una o más carteras no pertenecen a la empresa o están inactivas")
        }

        val existingWalletIds = jdbcTemplate.queryForList(
            "SELECT wallet_id FROM product_catalog_wallets WHERE catalog_id = ? AND active = TRUE",
            Int::class.java, catalogId
        )
        existingWalletIds.filter { !selectedWalletIds.contains(it) }.forEach { walletId ->
            jdbcTemplate.update("UPDATE product_catalog_wallets SET active = FALSE, updated_at = now() WHERE catalog_id = ? AND wallet_id = ?", catalogId, walletId)
            jdbcTemplate.update("UPDATE products SET active = FALSE WHERE product_id = (SELECT product_id FROM product_catalog_wallets WHERE catalog_id = ? AND wallet_id = ?)", catalogId, walletId)
        }

        request.wallets.distinctBy { it.walletId }.forEach { assignment ->
            val productId = linkedProductId(catalogId, assignment.walletId)
                ?: equivalentProductId(user.companyId, assignment.walletId, request.name)
                ?: createOperationalProduct(user, assignment.walletId, request, assignment)
            jdbcTemplate.update(
                """INSERT INTO product_catalog_wallets(catalog_id, wallet_id, product_id, value,
                           value_4_installments, value_6_installments, value_8_installments, value_10_installments, active)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, TRUE)
                   ON CONFLICT (catalog_id, wallet_id) DO UPDATE SET product_id = EXCLUDED.product_id,
                       value = EXCLUDED.value, value_4_installments = EXCLUDED.value_4_installments,
                       value_6_installments = EXCLUDED.value_6_installments,
                       value_8_installments = EXCLUDED.value_8_installments,
                       value_10_installments = EXCLUDED.value_10_installments, active = TRUE, updated_at = now()""",
                catalogId, assignment.walletId, productId, assignment.value, assignment.value4Installments,
                assignment.value6Installments, assignment.value8Installments, assignment.value10Installments
            )
            updateOperationalProduct(productId, request, assignment)
        }
    }

    private fun createOperationalProduct(user: ApplicationUser, walletId: Int, request: ProductCatalogRequest, assignment: ProductCatalogWalletRequest): Long =
        jdbcTemplate.queryForObject(
            """INSERT INTO products(company_id, name, description, value, cost, wallet_id, left_quantity,
                       value_4_installments, value_6_installments, value_8_installments, value_10_installments, active)
               VALUES (?, ?, ?, ?, ?, ?, 0, ?, ?, ?, ?, TRUE) RETURNING product_id""",
            arrayOf(user.companyId, request.name.trim(), request.description?.trim(), assignment.value ?: request.value,
                request.cost, walletId, assignment.value4Installments ?: request.value4Installments,
                assignment.value6Installments ?: request.value6Installments, assignment.value8Installments ?: request.value8Installments,
                assignment.value10Installments ?: request.value10Installments), Long::class.java
        )

    private fun updateOperationalProduct(productId: Long, request: ProductCatalogRequest, assignment: ProductCatalogWalletRequest) {
        jdbcTemplate.update(
            """UPDATE products SET name = ?, description = ?, value = ?, cost = ?,
                       value_4_installments = ?, value_6_installments = ?, value_8_installments = ?,
                       value_10_installments = ?, active = TRUE WHERE product_id = ?""",
            request.name.trim(), request.description?.trim(), assignment.value ?: request.value, request.cost,
            assignment.value4Installments ?: request.value4Installments,
            assignment.value6Installments ?: request.value6Installments,
            assignment.value8Installments ?: request.value8Installments,
            assignment.value10Installments ?: request.value10Installments, productId
        )
    }

    private fun linkedProductId(catalogId: Long, walletId: Int): Long? = jdbcTemplate.query(
        "SELECT product_id FROM product_catalog_wallets WHERE catalog_id = ? AND wallet_id = ?",
        arrayOf(catalogId, walletId)
    ) { rs, _ -> rs.getLong(1) }.firstOrNull()

    private fun equivalentProductId(companyId: Int, walletId: Int, name: String): Long? {
        val matches = jdbcTemplate.query(
            "SELECT product_id FROM products WHERE company_id = ? AND wallet_id = ? AND lower(trim(name)) = lower(trim(?))",
            arrayOf(companyId, walletId, name.trim())
        ) { rs, _ -> rs.getLong(1) }
        if (matches.size > 1) throw IllegalArgumentException("Hay más de un producto llamado ${name.trim()} en la cartera $walletId")
        return matches.firstOrNull()
    }

    private fun findOne(user: ApplicationUser, catalogId: Long): ProductCatalogResponse = jdbcTemplate.query(
        """SELECT catalog_id, name, description, value, cost, value_4_installments,
                  value_6_installments, value_8_installments, value_10_installments
           FROM product_catalogs WHERE catalog_id = ? AND company_id = ? AND active = TRUE""",
        arrayOf(catalogId, user.companyId)
    ) { rs, _ -> mapCatalog(rs, walletAssignments(catalogId)) }.firstOrNull()
        ?: throw IllegalArgumentException("Producto de catálogo no encontrado")

    private fun walletAssignments(catalogId: Long) = jdbcTemplate.query(
        """SELECT pcw.wallet_id, w.name wallet_name, pcw.product_id, pcw.value,
                  pcw.value_4_installments, pcw.value_6_installments,
                  pcw.value_8_installments, pcw.value_10_installments
           FROM product_catalog_wallets pcw JOIN wallets w ON w.wallet_id = pcw.wallet_id
           WHERE pcw.catalog_id = ? AND pcw.active = TRUE ORDER BY w.name""",
        arrayOf(catalogId)
    ) { rs, _ -> ProductCatalogWalletResponse(rs.getInt("wallet_id"), rs.getString("wallet_name"),
        rs.getLong("product_id"), rs.getBigDecimal("value"), rs.getBigDecimal("value_4_installments"),
        rs.getBigDecimal("value_6_installments"), rs.getBigDecimal("value_8_installments"),
        rs.getBigDecimal("value_10_installments")) }

    private fun mapCatalog(rs: ResultSet, wallets: List<ProductCatalogWalletResponse>) = ProductCatalogResponse(
        rs.getLong("catalog_id"), rs.getString("name"), rs.getString("description"), rs.getBigDecimal("value"),
        rs.getBigDecimal("cost"), rs.getBigDecimal("value_4_installments"), rs.getBigDecimal("value_6_installments"),
        rs.getBigDecimal("value_8_installments"), rs.getBigDecimal("value_10_installments"), wallets
    )

    private fun validate(request: ProductCatalogRequest) {
        if (request.name.trim().isEmpty()) throw IllegalArgumentException("El nombre es obligatorio")
        if (request.value < java.math.BigDecimal.ZERO) throw IllegalArgumentException("El precio de contado no puede ser negativo")
        if (request.wallets.isEmpty()) throw IllegalArgumentException("Selecciona al menos una cartera")
    }

    private fun requireAdministrator(user: ApplicationUser) {
        if (user.userProfileId != 1) throw SecurityException("Esta operación solo está disponible para administradores")
    }
}

