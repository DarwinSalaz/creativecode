package com.portafolio.services

import com.portafolio.dtos.InventoryMovementRequest
import com.portafolio.dtos.InventoryMovementBatchRequest
import com.portafolio.dtos.InventoryMovementResponse
import com.portafolio.dtos.InventoryTransferRequest
import com.portafolio.dtos.InventoryTransferResponse
import com.portafolio.entities.InventoryMovement
import com.portafolio.entities.MovementType
import com.portafolio.entities.Product
import com.portafolio.repositories.InventoryMovementRepository
import com.portafolio.repositories.ProductRepository
import com.portafolio.repositories.WalletGroupRepository
import com.portafolio.repositories.WalletRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.util.UUID

@Service
class InventoryMovementService(
    private val inventoryMovementRepository: InventoryMovementRepository,
    private val productRepository: ProductRepository,
    private val walletRepository: WalletRepository,
    private val walletGroupRepository: WalletGroupRepository
) {
    
    @Transactional
    fun registerMovement(request: InventoryMovementRequest, userId: Long, username: String): InventoryMovementResponse {
        validateMovementDate(request.movementType, request.movementDate)
        // Obtener el producto
        val product = productRepository.findById(request.productId)
            .orElseThrow { IllegalArgumentException("Producto no encontrado") }
        
        // Obtener la cartera
        val wallet = walletRepository.findById(request.walletId)
            .orElseThrow { IllegalArgumentException("Cartera no encontrada") }

        validateProductWallet(product, wallet.walletId, wallet.company.companyId)
        
        val previousQuantity = product.leftQuantity
        val newQuantity = when (request.movementType) {
            MovementType.ENTRADA -> previousQuantity + request.quantity
            MovementType.SALIDA -> {
                if (previousQuantity < request.quantity) {
                    // TODO solventar esto
                    //throw IllegalArgumentException("Stock insuficiente. Stock actual: $previousQuantity, Cantidad solicitada: ${request.quantity}")
                }
                previousQuantity - request.quantity
            }
        }
        
        // Crear el movimiento
        val movement = InventoryMovement(
            productId = request.productId,
            movementType = request.movementType,
            quantity = request.quantity,
            previousQuantity = previousQuantity,
            newQuantity = newQuantity,
            userId = userId,
            username = username,
            movementDate = request.movementDate
                ?.atTime(LocalTime.now().truncatedTo(ChronoUnit.SECONDS))
                ?: LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS),
            description = request.description,
            walletId = request.walletId
        )
        
        // Guardar el movimiento
        val savedMovement = inventoryMovementRepository.save(movement)
        
        // Actualizar la cantidad del producto
        product.leftQuantity = newQuantity
        productRepository.save(product)
        
        // Retornar respuesta
        return InventoryMovementResponse(
            id = savedMovement.id,
            productId = savedMovement.productId,
            productName = product.name,
            movementType = savedMovement.movementType,
            quantity = savedMovement.quantity,
            previousQuantity = savedMovement.previousQuantity,
            newQuantity = savedMovement.newQuantity,
            userId = savedMovement.userId,
            username = savedMovement.username,
            movementDate = savedMovement.movementDate,
            description = savedMovement.description,
            walletId = savedMovement.walletId,
            walletName = wallet.name
        )
    }

    @Transactional
    fun registerMovements(request: InventoryMovementBatchRequest, userId: Long, username: String): List<InventoryMovementResponse> {
        val wallet = walletRepository.findById(request.walletId)
            .orElseThrow { IllegalArgumentException("Cartera no encontrada") }

        val duplicatedProduct = request.items.groupBy { it.productId }.entries.firstOrNull { it.value.size > 1 }
        if (duplicatedProduct != null) {
            throw IllegalArgumentException("No se puede cargar el mismo producto más de una vez")
        }

        request.items.forEach { item ->
            val product = productRepository.findById(item.productId)
                .orElseThrow { IllegalArgumentException("Producto no encontrado: ${item.productId}") }
            validateProductWallet(product, wallet.walletId, wallet.company.companyId)
            if (request.movementType == MovementType.SALIDA && product.leftQuantity < item.quantity) {
                throw IllegalArgumentException("Stock insuficiente para ${product.name}")
            }
        }

        return request.items.map { item ->
            registerMovement(
                InventoryMovementRequest(
                    productId = item.productId,
                    movementType = request.movementType,
                    quantity = item.quantity,
                    description = request.description,
                    walletId = request.walletId,
                    movementDate = request.movementDate
                ),
                userId,
                username
            )
        }
    }

    private fun validateMovementDate(movementType: MovementType, movementDate: LocalDate?) {
        if (movementDate == null) return
        if (movementType != MovementType.ENTRADA) {
            throw IllegalArgumentException("La fecha manual solo se puede indicar para ingresos de inventario")
        }
        if (movementDate.isAfter(LocalDate.now())) {
            throw IllegalArgumentException("La fecha de ingreso no puede ser futura")
        }
    }

    private fun validateProductWallet(product: Product, walletId: Int, companyId: Int) {
        val belongsToWallet = product.wallet.walletId == walletId
        val belongsToSharedGroup = !belongsToWallet && walletGroupRepository.findAllWalletsGroup(walletId)
                .orEmpty()
                .any { it.walletId == product.wallet.walletId }

        if (product.company.companyId != companyId || (!belongsToWallet && !belongsToSharedGroup)) {
            throw IllegalArgumentException("El producto ${product.name} no pertenece a la cartera seleccionada ni a su inventario compartido")
        }
    }

    @Transactional
    fun transferInventory(request: InventoryTransferRequest, userId: Long, username: String): InventoryTransferResponse {
        if (request.sourceWalletId == request.targetWalletId) {
            throw IllegalArgumentException("La cartera de destino debe ser diferente a la de origen")
        }

        val sourceWallet = walletRepository.findById(request.sourceWalletId)
            .orElseThrow { IllegalArgumentException("Cartera de origen no encontrada") }
        val targetWallet = walletRepository.findById(request.targetWalletId)
            .orElseThrow { IllegalArgumentException("Cartera de destino no encontrada") }
        if (sourceWallet.company.companyId != targetWallet.company.companyId) {
            throw IllegalArgumentException("Las carteras deben pertenecer a la misma empresa")
        }

        val duplicatedProduct = request.items.groupBy { it.productId }.entries.firstOrNull { it.value.size > 1 }
        if (duplicatedProduct != null) {
            throw IllegalArgumentException("No se puede trasladar el mismo producto más de una vez")
        }

        val sourceProducts = request.items.map { item ->
            val product = productRepository.findById(item.productId)
                .orElseThrow { IllegalArgumentException("Producto no encontrado: ${item.productId}") }
            if (product.wallet.walletId != sourceWallet.walletId) {
                throw IllegalArgumentException("El producto ${product.name} no pertenece a la cartera de origen")
            }
            if (product.leftQuantity < item.quantity) {
                throw IllegalArgumentException("Stock insuficiente para ${product.name}. Disponible: ${product.leftQuantity}")
            }
            item to product
        }

        val reference = UUID.randomUUID().toString()
        val detail = request.description?.trim()?.takeIf { it.isNotEmpty() }
        val description = "Traslado $reference: ${sourceWallet.name} -> ${targetWallet.name}" +
            if (detail == null) "" else ". $detail"
        val movements = mutableListOf<InventoryMovementResponse>()

        sourceProducts.forEach { (item, sourceProduct) ->
            val equivalents = productRepository.findEquivalentProducts(
                targetWallet.walletId,
                sourceProduct.company.companyId,
                sourceProduct.name
            )
            if (equivalents.size > 1) {
                throw IllegalArgumentException("Hay varios productos llamados ${sourceProduct.name} en la cartera de destino")
            }
            val targetProduct = equivalents.firstOrNull() ?: productRepository.save(
                Product(
                    company = sourceProduct.company,
                    name = sourceProduct.name,
                    description = sourceProduct.description,
                    value = sourceProduct.value,
                    cost = sourceProduct.cost,
                    wallet = targetWallet,
                    leftQuantity = 0,
                    value4Installments = sourceProduct.value4Installments,
                    value6Installments = sourceProduct.value6Installments,
                    value8Installments = sourceProduct.value8Installments,
                    value10Installments = sourceProduct.value10Installments
                )
            )

            movements.add(registerMovement(
                InventoryMovementRequest(sourceProduct.productId, MovementType.SALIDA, item.quantity, description, sourceWallet.walletId),
                userId,
                username
            ))
            movements.add(registerMovement(
                InventoryMovementRequest(targetProduct.productId, MovementType.ENTRADA, item.quantity, description, targetWallet.walletId),
                userId,
                username
            ))
        }

        return InventoryTransferResponse(reference, sourceWallet.walletId, targetWallet.walletId, movements)
    }
    
    fun getMovementsByWalletIds(walletIds: List<Int>): List<InventoryMovementResponse> {
        val movements = inventoryMovementRepository.findByWalletIds(walletIds)
        return movements.map { movement ->
            val product = productRepository.findById(movement.productId).orElse(null)
            val wallet = walletRepository.findById(movement.walletId).orElse(null)
            
            InventoryMovementResponse(
                id = movement.id,
                productId = movement.productId,
                productName = product?.name ?: "Producto no encontrado",
                movementType = movement.movementType,
                quantity = movement.quantity,
                previousQuantity = movement.previousQuantity,
                newQuantity = movement.newQuantity,
                userId = movement.userId,
                username = movement.username,
                movementDate = movement.movementDate,
                description = movement.description,
                walletId = movement.walletId,
                walletName = wallet?.name ?: "Cartera no encontrada"
            )
        }
    }
    
    fun getMovementsByProductId(productId: Long): List<InventoryMovementResponse> {
        val movements = inventoryMovementRepository.findByProductId(productId)
        return movements.map { movement ->
            val product = productRepository.findById(movement.productId).orElse(null)
            val wallet = walletRepository.findById(movement.walletId).orElse(null)
            
            InventoryMovementResponse(
                id = movement.id,
                productId = movement.productId,
                productName = product?.name ?: "Producto no encontrado",
                movementType = movement.movementType,
                quantity = movement.quantity,
                previousQuantity = movement.previousQuantity,
                newQuantity = movement.newQuantity,
                userId = movement.userId,
                username = movement.username,
                movementDate = movement.movementDate,
                description = movement.description,
                walletId = movement.walletId,
                walletName = wallet?.name ?: "Cartera no encontrada"
            )
        }
    }
    
    fun getMovementsByDateRange(walletIds: List<Int>, startDate: LocalDateTime, endDate: LocalDateTime): List<InventoryMovementResponse> {
        val movements = inventoryMovementRepository.findByWalletIdsAndDateRange(walletIds, startDate, endDate)
        return movements.map { movement ->
            val product = productRepository.findById(movement.productId).orElse(null)
            val wallet = walletRepository.findById(movement.walletId).orElse(null)
            
            InventoryMovementResponse(
                id = movement.id,
                productId = movement.productId,
                productName = product?.name ?: "Producto no encontrado",
                movementType = movement.movementType,
                quantity = movement.quantity,
                previousQuantity = movement.previousQuantity,
                newQuantity = movement.newQuantity,
                userId = movement.userId,
                username = movement.username,
                movementDate = movement.movementDate,
                description = movement.description,
                walletId = movement.walletId,
                walletName = wallet?.name ?: "Cartera no encontrada"
            )
        }
    }
}
