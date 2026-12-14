package com.portafolio.dtos

import com.fasterxml.jackson.annotation.JsonProperty
import java.math.BigDecimal

data class ProductCatalogWalletRequest(
    @JsonProperty("wallet_id") val walletId: Int,
    val value: BigDecimal? = null,
    @JsonProperty("value_4_installments") val value4Installments: BigDecimal? = null,
    @JsonProperty("value_6_installments") val value6Installments: BigDecimal? = null,
    @JsonProperty("value_8_installments") val value8Installments: BigDecimal? = null,
    @JsonProperty("value_10_installments") val value10Installments: BigDecimal? = null
)

data class ProductCatalogRequest(
    val name: String,
    val description: String? = null,
    val value: BigDecimal,
    val cost: BigDecimal = BigDecimal.ZERO,
    @JsonProperty("value_4_installments") val value4Installments: BigDecimal? = null,
    @JsonProperty("value_6_installments") val value6Installments: BigDecimal? = null,
    @JsonProperty("value_8_installments") val value8Installments: BigDecimal? = null,
    @JsonProperty("value_10_installments") val value10Installments: BigDecimal? = null,
    val wallets: List<ProductCatalogWalletRequest> = emptyList()
)

data class ProductCatalogWalletResponse(
    @JsonProperty("wallet_id") val walletId: Int,
    @JsonProperty("wallet_name") val walletName: String,
    @JsonProperty("product_id") val productId: Long,
    val value: BigDecimal?,
    @JsonProperty("value_4_installments") val value4Installments: BigDecimal?,
    @JsonProperty("value_6_installments") val value6Installments: BigDecimal?,
    @JsonProperty("value_8_installments") val value8Installments: BigDecimal?,
    @JsonProperty("value_10_installments") val value10Installments: BigDecimal?
)

data class ProductCatalogResponse(
    @JsonProperty("catalog_id") val catalogId: Long,
    val name: String,
    val description: String?,
    val value: BigDecimal,
    val cost: BigDecimal,
    @JsonProperty("value_4_installments") val value4Installments: BigDecimal?,
    @JsonProperty("value_6_installments") val value6Installments: BigDecimal?,
    @JsonProperty("value_8_installments") val value8Installments: BigDecimal?,
    @JsonProperty("value_10_installments") val value10Installments: BigDecimal?,
    val wallets: List<ProductCatalogWalletResponse>
)

