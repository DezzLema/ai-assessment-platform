package ru.ritg.assessmentvt.data.repository

import kotlinx.coroutines.flow.first
import ru.ritg.assessmentvt.data.auth.CodeCheck
import ru.ritg.assessmentvt.data.auth.EmailVerificationService
import ru.ritg.assessmentvt.data.auth.PasswordHasher
import ru.ritg.assessmentvt.data.auth.VerificationCodeSender
import ru.ritg.assessmentvt.data.local.AccessDao
import ru.ritg.assessmentvt.data.local.AccountDeletionRequestEntity
import ru.ritg.assessmentvt.data.local.DeletionRequestStatus
import ru.ritg.assessmentvt.data.local.LegalDocumentType
import ru.ritg.assessmentvt.data.local.SessionManager
import ru.ritg.assessmentvt.data.local.UserConsentEntity
import ru.ritg.assessmentvt.data.local.UserEntity
import ru.ritg.assessmentvt.data.local.UserRole
import ru.ritg.assessmentvt.data.local.UserStatus
import ru.ritg.assessmentvt.data.local.VerificationPurpose
import ru.ritg.assessmentvt.data.local.nowMillis
import ru.ritg.assessmentvt.data.local.UserDao

sealed interface LoginOutcome {
    data class Success(val user: UserEntity) : LoginOutcome
    data class Failure(
        val message: String,
        val needsEmailVerification: Boolean = false,
        // Демо-код: почтовый сервер не подключён.
        val demoCode: String? = null
    ) : LoginOutcome
}

sealed interface RegisterOutcome {
    data class CodeSent(
        val email: String,
        val demoCode: String?,
        val expiresAt: Long
    ) : RegisterOutcome

    data class Failure(val message: String) : RegisterOutcome
}

sealed interface VerifyOutcome {
    data object Success : VerifyOutcome
    data class Failure(val message: String) : VerifyOutcome
}

// Регистрация, вход и подтверждение почты. Email в нижнем регистре и уникален,
// пароль хранится только хешем, без подтверждения почты студент войти не может.
class AuthRepository(
    private val userDao: UserDao,
    private val accessDao: AccessDao,
    private val auditRepository: AuditRepository,
    private val sessionManager: SessionManager,
    private val passwordHasher: PasswordHasher,
    private val verificationService: EmailVerificationService,
    private val codeSender: VerificationCodeSender,
    private val mobileSync: MobileSyncRepository? = null
) {

    private data class PendingRegistration(
        val email: String,
        val fullName: String,
        val password: String,
        val directionId: String?,
        val consentToPersonalData: Boolean
    )

    // Данные между запросом кода и подтверждением: аккаунт создаётся на verify.
    private var pendingRegistration: PendingRegistration? = null

    // Вход: сначала сервер, при его недоступности локальный кэш.
    suspend fun login(email: String, password: String): LoginOutcome {
        val normalized = email.trim().lowercase()
        if (normalized.isEmpty() || password.isEmpty()) {
            return LoginOutcome.Failure("Введите почту и пароль")
        }

        // Онлайн-вход через общий сервер: та же учётка, что и в веб-версии.
        when (val remote = mobileSync?.login(normalized, password)) {
            is RemoteResult.Success -> return LoginOutcome.Success(remote.value)

            is RemoteResult.Failure -> {
                if (!remote.network) return LoginOutcome.Failure(remote.message)
                // Сервер недоступен, пробуем локальный кэш.
            }

            else -> Unit
        }

        val user = userDao.findByEmail(normalized)
            ?: return LoginOutcome.Failure("Неверный логин или пароль")

        if (user.status == UserStatus.BLOCKED) {
            return LoginOutcome.Failure("Аккаунт заблокирован. Обратитесь к администратору.")
        }

        val now = nowMillis()
        val lockedUntil = user.lockedUntil
        if (lockedUntil != null && lockedUntil > now) {
            val minutes = ((lockedUntil - now) / 60_000L).coerceAtLeast(1)
            return LoginOutcome.Failure("Слишком много попыток входа. Повторите через $minutes мин.")
        }

        if (!passwordHasher.verify(password, user.passwordHash)) {
            userDao.registerFailedLogin(user.id, now)
            val attempts = user.failedLoginAttempts + 1
            if (attempts >= MAX_FAILED_ATTEMPTS) {
                val until = now + LOCK_MINUTES * 60_000L
                userDao.lockUntil(user.id, until, now)
                return LoginOutcome.Failure(
                    "Слишком много попыток входа. Вход заблокирован на $LOCK_MINUTES мин."
                )
            }
            return LoginOutcome.Failure("Неверный логин или пароль")
        }

        if (user.emailVerifiedAt == null) {
            val issued = issueCode(user, VerificationPurpose.EMAIL_VERIFY)
            return LoginOutcome.Failure(
                message = "Почта не подтверждена. Мы отправили новый код на ${user.email}.",
                needsEmailVerification = true,
                demoCode = issued
            )
        }

        userDao.registerSuccessfulLogin(user.id, now)
        // Старый хеш (меньше итераций или SHA-1) обновляем при успешном входе.
        if (passwordHasher.needsRehash(user.passwordHash)) {
            userDao.update(
                user.copy(
                    passwordHash = passwordHasher.hash(password),
                    passwordChangedAt = now,
                    updatedAt = now
                )
            )
        }
        sessionManager.saveSession(user.id, user.email, user.fullName)
        return LoginOutcome.Success(user.copy(lastLoginAt = now, failedLoginAttempts = 0, lockedUntil = null))
    }

    // Регистрация студента: код на почту, аккаунт создаётся при подтверждении.
    suspend fun register(
        fullName: String,
        directionId: String?,
        email: String,
        password: String,
        consentToPersonalData: Boolean
    ): RegisterOutcome {
        val name = fullName.trim()
        val normalized = email.trim().lowercase()

        if (name.length < 3) return RegisterOutcome.Failure("Укажите ФИО полностью")
        if (!EMAIL_PATTERN.matches(normalized)) {
            return RegisterOutcome.Failure("Проверьте адрес почты")
        }
        if (password.length < PasswordHasher.MIN_PASSWORD_LENGTH) {
            return RegisterOutcome.Failure(
                "Пароль должен быть не короче ${PasswordHasher.MIN_PASSWORD_LENGTH} символов"
            )
        }
        if (!consentToPersonalData) {
            return RegisterOutcome.Failure("Без согласия на обработку персональных данных регистрация невозможна")
        }

        pendingRegistration = PendingRegistration(
            email = normalized,
            fullName = name,
            password = password,
            directionId = directionId,
            consentToPersonalData = consentToPersonalData
        )

        // Регистрация на сервере: аккаунт сразу общий с веб-версией.
        when (val remote = mobileSync?.requestRegistrationCode(normalized)) {
            is RemoteResult.Success -> {
                return RegisterOutcome.CodeSent(
                    email = normalized,
                    demoCode = remote.value.debugCode,
                    expiresAt = nowMillis() + EmailVerificationService.DEFAULT_TTL_MINUTES * 60_000L
                )
            }

            is RemoteResult.Failure -> {
                if (!remote.network) return RegisterOutcome.Failure(remote.message)
            }

            else -> Unit
        }

        if (userDao.countWithEmail(normalized) > 0) {
            return RegisterOutcome.Failure("Пользователь с такой почтой уже существует")
        }

        val now = nowMillis()
        val user = UserEntity(
            email = normalized,
            passwordHash = passwordHasher.hash(password),
            fullName = name,
            role = UserRole.STUDENT,
            directionId = directionId,
            emailVerifiedAt = null,
            createdAt = now,
            updatedAt = now
        )
        userDao.insert(user)

        val consentDocument = accessDao.currentDocument(LegalDocumentType.PERSONAL_DATA_CONSENT, now)
        if (consentDocument != null) {
            accessDao.insertConsent(
                UserConsentEntity(
                    userId = user.id,
                    legalDocumentId = consentDocument.id,
                    acceptedAt = now
                )
            )
        }

        auditRepository.log(
            actorId = user.id,
            action = AuditRepository.ACTION_USER_CREATED,
            entityType = "user",
            entityId = user.id,
            after = auditRepository.snapshot(
                "email" to user.email,
                "role" to user.role.wire,
                "self" to true
            )
        )

        val issued = issueCode(user, VerificationPurpose.EMAIL_VERIFY)
        return RegisterOutcome.CodeSent(
            email = user.email,
            demoCode = issued,
            expiresAt = now + EmailVerificationService.DEFAULT_TTL_MINUTES * 60_000L
        )
    }

    // Повторно отправляет код подтверждения.
    suspend fun resendCode(email: String): RegisterOutcome {
        val normalized = email.trim().lowercase()

        if (pendingRegistration?.email == normalized) {
            when (val remote = mobileSync?.requestRegistrationCode(normalized)) {
                is RemoteResult.Success -> {
                    return RegisterOutcome.CodeSent(
                        email = normalized,
                        demoCode = remote.value.debugCode,
                        expiresAt = nowMillis() +
                            EmailVerificationService.DEFAULT_TTL_MINUTES * 60_000L
                    )
                }

                is RemoteResult.Failure -> if (!remote.network) {
                    return RegisterOutcome.Failure(remote.message)
                }

                else -> Unit
            }
        }

        val user = userDao.findByEmail(normalized)
            ?: return RegisterOutcome.Failure("Пользователь не найден")
        if (user.emailVerifiedAt != null) {
            return RegisterOutcome.Failure("Почта уже подтверждена — можно войти")
        }
        val issued = issueCode(user, VerificationPurpose.EMAIL_VERIFY)
        return RegisterOutcome.CodeSent(
            email = user.email,
            demoCode = issued,
            expiresAt = nowMillis() + EmailVerificationService.DEFAULT_TTL_MINUTES * 60_000L
        )
    }

    // Проверяет код и подтверждает почту.
    suspend fun verifyEmail(email: String, code: String): VerifyOutcome {
        val normalized = email.trim().lowercase()

        // Сначала пробуем сервер: он выдаёт код и создаёт общий аккаунт.
        val pending = pendingRegistration?.takeIf { it.email == normalized }

        if (pending != null && mobileSync != null) {
            when (
                val remote = mobileSync.verifyRegistration(
                    fullName = pending.fullName,
                    email = normalized,
                    code = code,
                    password = pending.password,
                    directionId = pending.directionId,
                    consent = pending.consentToPersonalData
                )
            ) {
                is RemoteResult.Success -> {
                    pendingRegistration = null
                    return VerifyOutcome.Success
                }

                is RemoteResult.Failure -> if (!remote.network) {
                    return VerifyOutcome.Failure(remote.message)
                }

                else -> Unit
            }
        }

        return when (val check = verificationService.consume(normalized, VerificationPurpose.EMAIL_VERIFY, code)) {
            CodeCheck.Ok -> {
                val user = userDao.findByEmail(normalized)
                    ?: return VerifyOutcome.Failure("Пользователь не найден")
                userDao.markEmailVerified(user.id, nowMillis())
                VerifyOutcome.Success
            }

            CodeCheck.NotFound -> VerifyOutcome.Failure("Код не найден или уже использован")
            CodeCheck.Expired -> VerifyOutcome.Failure("Код истёк. Запросите новый.")
            CodeCheck.TooManyAttempts -> VerifyOutcome.Failure("Слишком много попыток. Запросите новый код.")
            CodeCheck.Wrong -> VerifyOutcome.Failure("Неверный код")
        }
    }

    // Текущий пользователь из локальной базы.
    suspend fun currentUser(): UserEntity? {
        val id = sessionManager.userId.first()
        if (id.isNotBlank()) {
            userDao.getById(id)?.let { return it }
        }
        val email = sessionManager.userEmail.first()
        return if (email.isNotBlank()) userDao.findByEmail(email.lowercase()) else null
    }

    // Выход: чистим сессию и токены.
    suspend fun logout() {
        mobileSync?.logout()
        sessionManager.clearSession()
    }

    // Удаление аккаунта (требование Google Play). Сначала сервер: без его подтверждения
    // аккаунт не удаляем, иначе данные разъедутся с веб-версией. После успеха чистим кэш.
    // Сами данные удаляются на сервере не раньше purgeAfter.
    suspend fun requestAccountDeletion(userId: String, reason: String?): Result<Unit> {
        val user = userDao.getById(userId)
            ?: return Result.failure(IllegalStateException("Профиль не найден"))
        if (user.isProtected) {
            return Result.failure(
                IllegalStateException("Защищённую учётную запись удалить нельзя")
            )
        }

        when (val remote = mobileSync?.deleteAccount()) {
            is RemoteResult.Success -> Unit
            is RemoteResult.Failure -> return Result.failure(IllegalStateException(remote.message))
            else -> return Result.failure(
                IllegalStateException("Нет связи с сервером. Аккаунт не удалён — повторите позже.")
            )
        }

        val now = nowMillis()
        val purgeAfter = now + DELETION_GRACE_DAYS * 24L * 60L * 60L * 1000L

        accessDao.insertDeletionRequest(
            AccountDeletionRequestEntity(
                userId = userId,
                requestedAt = now,
                scheduledFor = purgeAfter,
                status = DeletionRequestStatus.PENDING,
                reason = reason
            )
        )
        userDao.softDelete(userId, UserStatus.BLOCKED, now)
        userDao.markDeletionRequested(userId, now, purgeAfter)
        accessDao.revokeTokensForUser(userId, now)

        auditRepository.log(
            actorId = userId,
            action = AuditRepository.ACTION_USER_DELETED,
            entityType = "user",
            entityId = userId,
            before = auditRepository.snapshot("email" to user.email),
            after = auditRepository.snapshot("purgeAfter" to purgeAfter, "self" to true)
        )
        mobileSync?.logout()
        sessionManager.clearSession()
        return Result.success(Unit)
    }

    // Выдаёт код подтверждения и отправляет его пользователю.
    private suspend fun issueCode(user: UserEntity, purpose: VerificationPurpose): String? {
        val issued = verificationService.issue(user.id, user.email, purpose)
        codeSender.send(user.email, issued.code, purpose)
        return issued.code
    }

    companion object {
        const val MAX_FAILED_ATTEMPTS = 5
        const val LOCK_MINUTES = 15
        const val DELETION_GRACE_DAYS = 30

        private val EMAIL_PATTERN = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]{2,}$")
    }
}
