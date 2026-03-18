package com.pswidersk

import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route

fun Route.userRouting(userRepository: UserRepository) {
    route("/api/v1/users") {
        get {
            call.requireAdminSession() ?: return@get
            call.respond(userRepository.listUsers().map { it.toResponse() })
        }

        post {
            call.requireAdminSession() ?: return@post
            val request = call.receive<UserCreateRequest>()
            val created = userRepository.createUser(request)
            call.respond(HttpStatusCode.Created, created.toResponse())
        }

        put("/{id}") {
            call.requireAdminSession() ?: return@put
            val id = call.parameters["id"]?.toLongOrNull() ?: throw IllegalArgumentException("Invalid user id")
            val request = call.receive<UserUpdateRequest>()
            val updated = userRepository.updateUser(id, request)
            call.respond(updated.toResponse())
        }

        put("/{id}/password") {
            call.requireAdminSession() ?: return@put
            val id = call.parameters["id"]?.toLongOrNull() ?: throw IllegalArgumentException("Invalid user id")
            val request = call.receive<PasswordChangeRequest>()
            userRepository.updatePassword(id, request.password)
            call.respond(ApiMessageResponse(true, "Password updated"))
        }

        delete("/{id}") {
            call.requireAdminSession() ?: return@delete
            val id = call.parameters["id"]?.toLongOrNull() ?: throw IllegalArgumentException("Invalid user id")
            userRepository.deleteUser(id)
            call.respond(ApiMessageResponse(true, "User deleted"))
        }
    }
}
