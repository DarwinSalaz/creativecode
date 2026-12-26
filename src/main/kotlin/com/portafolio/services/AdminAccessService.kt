package com.portafolio.services

import com.portafolio.dtos.AdminActorDto
import com.portafolio.entities.ApplicationUser
import com.portafolio.repositories.ApplicationUserRepository
import io.jsonwebtoken.JwtException
import org.springframework.stereotype.Service

class AdminApiException(val status: Int, override val message: String) : RuntimeException(message)

@Service
class AdminAccessService(
    private val applicationUserService: ApplicationUserService,
    private val applicationUserRepository: ApplicationUserRepository
) {
    fun authenticate(authorization: String?): ApplicationUser {
        if (authorization.isNullOrBlank()) throw AdminApiException(401, "Debes iniciar sesión")
        val token = if (authorization.startsWith("Bearer ")) authorization.substring(7) else authorization
        val username = try {
            applicationUserService.verifyToken(token)
        } catch (_: JwtException) {
            throw AdminApiException(401, "La sesión venció o no es válida")
        } catch (_: Exception) {
            throw AdminApiException(401, "La sesión venció o no es válida")
        }
        val user = applicationUserRepository.findByUsername(username)
            ?: throw AdminApiException(401, "El usuario ya no existe")
        if (!user.active) throw AdminApiException(403, "El usuario está inactivo")
        if (user.userProfileId != 1) throw AdminApiException(403, "Esta consola es exclusiva para administradores")
        return user
    }

    fun actor(user: ApplicationUser) = AdminActorDto(user.username, user.name, user.lastName)
}
