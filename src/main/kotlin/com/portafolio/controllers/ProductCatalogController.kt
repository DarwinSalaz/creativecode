package com.portafolio.controllers

import com.portafolio.dtos.ProductCatalogRequest
import com.portafolio.entities.ApplicationUser
import com.portafolio.repositories.ApplicationUserRepository
import com.portafolio.services.ApplicationUserService
import com.portafolio.services.ProductCatalogService
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*

@RestController
@CrossOrigin(origins = ["*"], allowedHeaders = ["*"])
class ProductCatalogController(
    private val productCatalogService: ProductCatalogService,
    private val applicationUserService: ApplicationUserService,
    private val applicationUserRepository: ApplicationUserRepository
) {
    @GetMapping("/product-catalogs")
    fun list(@RequestHeader("Authorization") authorization: String) = respond(authorization) { productCatalogService.list(it) }

    @PostMapping("/product-catalogs")
    fun create(@RequestHeader("Authorization") authorization: String, @RequestBody request: ProductCatalogRequest) =
        respond(authorization) { productCatalogService.create(it, request) }

    @PutMapping("/product-catalogs/{catalogId}")
    fun update(@PathVariable catalogId: Long, @RequestHeader("Authorization") authorization: String,
               @RequestBody request: ProductCatalogRequest) =
        respond(authorization) { productCatalogService.update(it, catalogId, request) }

    private fun respond(authorization: String, action: (ApplicationUser) -> Any): ResponseEntity<Any> {
        return try {
            val token = if (authorization.startsWith("Bearer ")) authorization.substring(7) else authorization
            val username = applicationUserService.verifyToken(token)
            val user = applicationUserRepository.findByUsername(username)
                ?: return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(mapOf("message" to "Usuario no autorizado"))
            ResponseEntity.ok(action(user))
        } catch (error: SecurityException) {
            ResponseEntity.status(HttpStatus.FORBIDDEN).body(mapOf("message" to (error.message ?: "Operación no autorizada")))
        } catch (error: IllegalArgumentException) {
            ResponseEntity.badRequest().body(mapOf("message" to (error.message ?: "Solicitud inválida")))
        }
    }
}

