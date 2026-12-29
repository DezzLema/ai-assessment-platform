package ru.ritg.assessmentritg.data.repository

import ru.ritg.assessmentritg.data.auth.PasswordHasher
import ru.ritg.assessmentritg.data.local.UserDao
import ru.ritg.assessmentritg.data.local.UserEntity
import ru.ritg.assessmentritg.data.local.UserRole
import ru.ritg.assessmentritg.data.local.UserStatus
import ru.ritg.assessmentritg.data.local.nowMillis

sealed interface UserChangeResult {
    data object Success : UserChangeResult
    data class Failure(val message: String) : UserChangeResult
}

// Управление пользователями со стороны администратора.
// Последнего администратора защищаем, удаление мягкое.
class UserAdminRepository(
    private val userDao: UserDao,
    private val auditRepository: AuditRepository,
    private val passwordHasher: PasswordHasher,
    private val mobileSync: MobileSyncRepository? = null
) {

    // Создаёт пользователя, сначала на сервере, потом локально.
    suspend fun addUser(
        actorId: String?,
        fullName: String,
        email: String,
        password: String,
        role: UserRole,
        directionId: String?
    ): UserChangeResult {
        val name = fullName.trim()
        val normalized = email.trim().lowercase()
        if (name.length < 3) return UserChangeResult.Failure("Укажите ФИО полностью")
        if (!EMAIL_PATTERN.matches(normalized)) return UserChangeResult.Failure("Проверьте адрес почты")
        if (password.length < PasswordHasher.MIN_PASSWORD_LENGTH) {
            return UserChangeResult.Failure(
                "Пароль должен быть не короче ${PasswordHasher.MIN_PASSWORD_LENGTH} символов"
            )
        }
        if (userDao.countWithEmail(normalized) > 0) {
            return UserChangeResult.Failure("Пользователь с такой почтой уже существует")
        }
        if (role == UserRole.STUDENT && directionId == null) {
            return UserChangeResult.Failure("Для сотрудника выберите направление")
        }

        val now = nowMillis()
        val user = UserEntity(
            email = normalized,
            passwordHash = passwordHasher.hash(password),
            fullName = name,
            role = role,
            directionId = directionId,
            // Администратор создаёт учётку лично и тем самым подтверждает почту.
            emailVerifiedAt = now,
            createdBy = actorId,
            createdAt = now,
            updatedAt = now
        )

        when (val remote = mobileSync?.createUser(user, password)) {
            is RemoteResult.Success, is RemoteResult.Skipped, null -> Unit
            is RemoteResult.Failure -> return UserChangeResult.Failure(remote.message)
        }

        userDao.insert(user)
        auditRepository.log(
            actorId = actorId,
            action = AuditRepository.ACTION_USER_CREATED,
            entityType = "user",
            entityId = user.id,
            after = auditRepository.snapshot(
                "email" to user.email,
                "fullName" to user.fullName,
                "role" to user.role.wire
            )
        )
        return UserChangeResult.Success
    }

    // Меняет роль, последнего администратора понизить нельзя.
    suspend fun changeRole(actorId: String?, targetId: String, role: UserRole): UserChangeResult {
        val target = userDao.getById(targetId) ?: return UserChangeResult.Failure("Пользователь не найден")
        if (target.isProtected && role != UserRole.ADMIN) {
            return UserChangeResult.Failure("Нельзя понизить защищённого администратора")
        }
        if (target.role == UserRole.ADMIN && role != UserRole.ADMIN &&
            userDao.countAdmins() <= 1
        ) {
            return UserChangeResult.Failure("Нельзя понизить последнего администратора")
        }

        when (val remote = mobileSync?.updateUser(target.copy(role = role))) {
            is RemoteResult.Success, is RemoteResult.Skipped, null -> Unit
            is RemoteResult.Failure -> return UserChangeResult.Failure(remote.message)
        }

        userDao.update(target.copy(role = role, updatedAt = nowMillis()))
        auditRepository.log(
            actorId = actorId,
            action = "user.role_changed",
            entityType = "user",
            entityId = targetId,
            before = auditRepository.snapshot("role" to target.role.wire),
            after = auditRepository.snapshot("role" to role.wire)
        )
        return UserChangeResult.Success
    }

    // Мягко удаляет пользователя. Защищённого администратора удалить нельзя.
    suspend fun deleteUser(actorId: String?, targetId: String): UserChangeResult {
        if (actorId == targetId) {
            return UserChangeResult.Failure("Нельзя удалить собственную учётную запись")
        }
        val target = userDao.getById(targetId)
            ?: return UserChangeResult.Failure("Пользователь не найден")
        if (target.isProtected) {
            return UserChangeResult.Failure("Защищённого администратора удалить нельзя")
        }
        if (target.role == UserRole.ADMIN && userDao.countAdmins() <= 1) {
            return UserChangeResult.Failure("Нельзя удалить последнего администратора")
        }

        when (val remote = mobileSync?.deleteUser(targetId)) {
            is RemoteResult.Success, is RemoteResult.Skipped, null -> Unit
            is RemoteResult.Failure -> return UserChangeResult.Failure(remote.message)
        }

        userDao.softDelete(targetId, UserStatus.BLOCKED, nowMillis())
        auditRepository.log(
            actorId = actorId,
            action = AuditRepository.ACTION_USER_DELETED,
            entityType = "user",
            entityId = targetId,
            before = auditRepository.snapshot(
                "email" to target.email,
                "role" to target.role.wire
            )
        )
        return UserChangeResult.Success
    }

    private companion object {
        val EMAIL_PATTERN = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]{2,}$")
    }
}
