<script setup>
const config = useRuntimeConfig()

const mode = ref('login')
const user = ref(null)
const subjects = ref([])
const attempts = ref([])
const adminSubjects = ref([])
const adminUsers = ref([])
const currentAttempt = ref(null)
const draftMessage = ref('')
const busy = ref(false)
const message = ref('')
const errorMessage = ref('')
const codeRequested = ref(false)
const editingSubjectId = ref(null)

const materialFiles = reactive({})
const materialInputKeys = reactive({})

const isManager = computed(() =>
  ['admin', 'staff'].includes(user.value?.role),
)

const loginForm = reactive({
  email: '',
  password: '',
})

const registrationForm = reactive({
  name: '',
  email: '',
  code: '',
  password: '',
  password_confirmation: '',
})

const subjectForm = reactive({
  name: '',
  description: '',
  is_active: true,
  max_attempts: '',
})

const availableRoles = [
  { value: 'user', label: 'Пользователь' },
  { value: 'staff', label: 'Сотрудник' },
  { value: 'admin', label: 'Администратор' },
]

function readCsrfToken() {
  const cookie = document.cookie
    .split('; ')
    .find((item) => item.startsWith('XSRF-TOKEN='))

  if (!cookie) {
    throw new Error('Не найдена CSRF-cookie. Обновите страницу и попробуйте снова.')
  }

  return decodeURIComponent(cookie.substring('XSRF-TOKEN='.length))
}

async function apiRequest(path, options = {}) {
  const method = (options.method || 'GET').toUpperCase()
  const headers = {
    Accept: 'application/json',
    ...options.headers,
  }

  if (method !== 'GET') {
    await $fetch('/sanctum/csrf-cookie', {
      baseURL: config.public.apiBase,
      credentials: 'include',
    })

    headers['X-XSRF-TOKEN'] = readCsrfToken()
  }

  return await $fetch(path, {
    baseURL: config.public.apiBase,
    credentials: 'include',
    ...options,
    headers,
  })
}

function getErrorMessage(error) {
  const data = error?.data

  if (data?.errors) {
    const firstError = Object.values(data.errors).flat()[0]
    if (firstError) return firstError
  }

  return data?.message || error?.message || 'Произошла ошибка. Попробуйте ещё раз.'
}

async function loadDashboard() {
  const requests = [
    apiRequest('/api/subjects'),
    apiRequest('/api/attempts'),
  ]

  if (user.value?.role === 'admin') {
    requests.push(
      apiRequest('/api/admin/subjects'),
      apiRequest('/api/admin/users'),
    )
  }

  const results = await Promise.all(requests)

  subjects.value = results[0].data
  attempts.value = results[1].data

  if (user.value?.role === 'admin') {
    adminSubjects.value = results[2].data
    adminUsers.value = results[3].data
  } else {
    adminSubjects.value = []
    adminUsers.value = []
  }
}

async function selectAttempt(attemptId) {
  errorMessage.value = ''

  try {
    const result = await apiRequest(`/api/attempts/${attemptId}`)
    currentAttempt.value = result.data
    draftMessage.value = ''
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  }
}

async function startAttempt(subject) {
  busy.value = true
  message.value = ''
  errorMessage.value = ''

  try {
    const result = await apiRequest(`/api/subjects/${subject.id}/attempts`, {
      method: 'POST',
    })

    await loadDashboard()
    await selectAttempt(result.data.id)
    message.value = 'Попытка начата.'
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    busy.value = false
  }
}

async function sendMessage() {
  const content = draftMessage.value.trim()

  if (!content || !currentAttempt.value || busy.value) return

  busy.value = true
  message.value = ''
  errorMessage.value = ''

  try {
    const attemptId = currentAttempt.value.id
    const result = await apiRequest(`/api/attempts/${attemptId}/messages`, {
      method: 'POST',
      body: { content },
    })

    if (result.assistant_message) {
      await loadDashboard()
      await selectAttempt(attemptId)
      message.value = result.result?.needs_review
        ? 'Ответ проверен и отправлен преподавателю на дополнительную проверку.'
        : 'Ответ проверен.'
    } else {
      currentAttempt.value.messages = [
        ...(currentAttempt.value.messages || []),
        result.data,
      ]
      draftMessage.value = ''
    }
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    busy.value = false
  }
}

async function completeAttempt() {
  if (!currentAttempt.value || busy.value) return

  const confirmed = window.confirm(
    'Завершить попытку? После этого отправлять сообщения будет нельзя.',
  )
  if (!confirmed) return

  busy.value = true
  message.value = ''
  errorMessage.value = ''

  try {
    const attemptId = currentAttempt.value.id

    await apiRequest(`/api/attempts/${attemptId}/complete`, {
      method: 'POST',
    })

    await loadDashboard()
    await selectAttempt(attemptId)
    message.value = 'Попытка завершена.'
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    busy.value = false
  }
}

function resetSubjectForm() {
  editingSubjectId.value = null
  subjectForm.name = ''
  subjectForm.description = ''
  subjectForm.is_active = true
  subjectForm.max_attempts = ''
}

function editSubject(subject) {
  editingSubjectId.value = subject.id
  subjectForm.name = subject.name
  subjectForm.description = subject.description || ''
  subjectForm.is_active = subject.is_active
  subjectForm.max_attempts = subject.max_attempts ?? ''
  message.value = ''
  errorMessage.value = ''
}

async function saveSubject() {
  if (busy.value) return

  busy.value = true
  message.value = ''
  errorMessage.value = ''

  const payload = {
    name: subjectForm.name.trim(),
    description: subjectForm.description.trim() || null,
    is_active: subjectForm.is_active,
    max_attempts:
      subjectForm.max_attempts === '' ? null : Number(subjectForm.max_attempts),
  }

  try {
    if (editingSubjectId.value) {
      await apiRequest(`/api/admin/subjects/${editingSubjectId.value}`, {
        method: 'PATCH',
        body: payload,
      })
      message.value = 'Предмет обновлён.'
    } else {
      await apiRequest('/api/admin/subjects', {
        method: 'POST',
        body: payload,
      })
      message.value = 'Предмет создан.'
    }

    resetSubjectForm()
    await loadDashboard()
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    busy.value = false
  }
}

function selectMaterial(subject, event) {
  materialFiles[subject.id] = event.target.files?.[0] || null
}

async function uploadMaterial(subject) {
  const file = materialFiles[subject.id]

  if (!file || busy.value) {
    if (!file) {
      errorMessage.value = 'Выберите файл учебного материала.'
    }
    return
  }

  busy.value = true
  message.value = ''
  errorMessage.value = ''

  try {
    const formData = new FormData()
    formData.append('material', file)

    const result = await apiRequest(
      `/api/admin/subjects/${subject.id}/material`,
      {
        method: 'POST',
        body: formData,
      },
    )

    materialFiles[subject.id] = null
    materialInputKeys[subject.id] = (materialInputKeys[subject.id] || 0) + 1

    await loadDashboard()

    const chunkCount = result.data.chunks_count ?? 0
    message.value = `Материал загружен и обработан. Подготовлено фрагментов: ${chunkCount}.`
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    busy.value = false
  }
}

async function toggleSubject(subject) {
  busy.value = true
  message.value = ''
  errorMessage.value = ''

  try {
    await apiRequest(`/api/admin/subjects/${subject.id}`, {
      method: 'PATCH',
      body: { is_active: !subject.is_active },
    })

    await loadDashboard()
    message.value = subject.is_active
      ? 'Предмет деактивирован.'
      : 'Предмет активирован.'
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    busy.value = false
  }
}

async function deleteSubject(subject) {
  if (busy.value) return

  const confirmed = window.confirm(
    `Удалить предмет «${subject.name}»? Это действие нельзя отменить.`,
  )
  if (!confirmed) return

  busy.value = true
  message.value = ''
  errorMessage.value = ''

  try {
    await apiRequest(`/api/admin/subjects/${subject.id}`, {
      method: 'DELETE',
    })

    await loadDashboard()
    message.value = 'Предмет удалён.'
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    busy.value = false
  }
}

async function updateUserRole(account, event) {
  const newRole = event.target.value
  const previousRole = account.role

  if (newRole === previousRole || account.id === user.value?.id || busy.value) {
    event.target.value = previousRole
    return
  }

  busy.value = true
  message.value = ''
  errorMessage.value = ''

  try {
    const result = await apiRequest(`/api/admin/users/${account.id}/role`, {
      method: 'PATCH',
      body: { role: newRole },
    })

    account.role = result.data.role
    message.value = `Роль пользователя ${account.email} обновлена.`
  } catch (error) {
    event.target.value = previousRole
    errorMessage.value = getErrorMessage(error)
  } finally {
    busy.value = false
  }
}

function roleLabel(role) {
  return availableRoles.find((item) => item.value === role)?.label || role
}

async function login() {
  busy.value = true
  message.value = ''
  errorMessage.value = ''

  try {
    const result = await apiRequest('/api/login', {
      method: 'POST',
      body: loginForm,
    })

    user.value = result.data
    await loadDashboard()
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    busy.value = false
  }
}

async function requestRegistrationCode() {
  busy.value = true
  message.value = ''
  errorMessage.value = ''

  try {
    const result = await apiRequest('/api/register/request-code', {
      method: 'POST',
      body: { email: registrationForm.email },
    })

    codeRequested.value = true
    message.value = result.message
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    busy.value = false
  }
}

async function verifyRegistration() {
  busy.value = true
  message.value = ''
  errorMessage.value = ''

  try {
    const result = await apiRequest('/api/register/verify', {
      method: 'POST',
      body: registrationForm,
    })

    user.value = result.data
    await loadDashboard()
    message.value = result.message
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    busy.value = false
  }
}

async function logout() {
  busy.value = true
  errorMessage.value = ''

  try {
    await apiRequest('/api/logout', { method: 'POST' })

    user.value = null
    subjects.value = []
    attempts.value = []
    adminSubjects.value = []
    adminUsers.value = []
    currentAttempt.value = null
    message.value = 'Вы вышли из системы.'
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    busy.value = false
  }
}

function selectMode(nextMode) {
  mode.value = nextMode
  message.value = ''
  errorMessage.value = ''
  codeRequested.value = false
}

function formatDate(value) {
  if (!value) return '—'

  return new Date(value).toLocaleString('ru-RU')
}

function resultSummary(result) {
  if (typeof result?.score === 'number') {
    const score = `${Math.round(result.score * 100)}%`
    return result.needs_review
      ? `${score}, нужна проверка`
      : score
  }

  return result == null ? 'Результат не рассчитан' : 'Результат доступен'
}

function formatResult(result) {
  return JSON.stringify(result, null, 2)
}

onMounted(async () => {
  try {
    const result = await apiRequest('/api/me')
    user.value = result.data
    await loadDashboard()
  } catch {
  }
})
</script>

<template>
  <main class="page">
    <section class="card">
      <h1>AI Assessment Platform</h1>

      <template v-if="user">
        <h2>Здравствуйте, {{ user.name }}!</h2>
        <p>Вы вошли как <strong>{{ roleLabel(user.role) }}</strong>.</p>
        <p>{{ user.email }}</p>

        <section v-if="user.role === 'admin'" class="admin-section">
          <h2>Управление предметами</h2>

          <form class="subject-form" @submit.prevent="saveSubject">
            <h3>{{ editingSubjectId ? 'Редактировать предмет' : 'Новый предмет' }}</h3>

            <label>
              Название
              <input
                v-model.trim="subjectForm.name"
                type="text"
                maxlength="255"
                required
              >
            </label>

            <label>
              Описание
              <textarea
                v-model="subjectForm.description"
                rows="3"
                maxlength="10000"
              />
            </label>

            <label>
              Максимальное количество попыток
              <input
                v-model="subjectForm.max_attempts"
                type="number"
                min="1"
                placeholder="Не задано"
              >
              <small class="muted">
                Оставь пустым, пока лимит не подтверждён заказчиком.
              </small>
            </label>

            <label class="checkbox-label">
              <input v-model="subjectForm.is_active" type="checkbox">
              Активный предмет
            </label>

            <div class="button-row">
              <button :disabled="busy" type="submit">
                {{ busy ? 'Сохраняем…' : editingSubjectId ? 'Сохранить изменения' : 'Создать предмет' }}
              </button>

              <button
                v-if="editingSubjectId"
                class="secondary-button"
                :disabled="busy"
                type="button"
                @click="resetSubjectForm"
              >
                Отмена
              </button>
            </div>
          </form>

          <h3>Все предметы</h3>

          <p v-if="adminSubjects.length === 0" class="muted">
            Предметов пока нет.
          </p>

          <article
            v-for="subject in adminSubjects"
            :key="subject.id"
            class="item admin-item"
          >
            <div>
              <h4>{{ subject.name }}</h4>
              <p v-if="subject.description">{{ subject.description }}</p>
              <p class="muted">
                {{ subject.is_active ? 'Активен' : 'Неактивен' }}
                <span v-if="subject.max_attempts">
                  · Лимит попыток: {{ subject.max_attempts }}
                </span>
              </p>
              <p v-if="subject.material_original_name" class="muted">
                Учебный материал: {{ subject.material_original_name }}
                <span v-if="subject.material_uploaded_at">
                  · загружен {{ formatDate(subject.material_uploaded_at) }}
                </span>
              </p>
              <p v-else class="muted">
                Учебный материал ещё не загружен.
              </p>
            </div>

            <form
              class="material-upload"
              @submit.prevent="uploadMaterial(subject)"
            >
              <label>
                Учебный материал
                <input
                  :key="materialInputKeys[subject.id] || 0"
                  type="file"
                  accept=".pdf,.txt,.md,.doc,.docx"
                  :disabled="busy"
                  @change="selectMaterial(subject, $event)"
                >
                <small class="muted">
                  Поддерживаются PDF, TXT, MD, DOC и DOCX. Максимальный размер — 50 МБ.
                </small>
              </label>

              <button
                class="secondary-button"
                type="submit"
                :disabled="busy || !materialFiles[subject.id]"
              >
                {{ busy ? 'Обрабатываем…' : 'Загрузить и обработать' }}
              </button>
            </form>

            <div class="button-row">
              <button
                class="secondary-button"
                :disabled="busy"
                @click="editSubject(subject)"
              >
                Изменить
              </button>

              <button
                class="secondary-button"
                :disabled="busy"
                @click="toggleSubject(subject)"
              >
                {{ subject.is_active ? 'Деактивировать' : 'Активировать' }}
              </button>

              <button
                class="danger-button"
                :disabled="busy"
                @click="deleteSubject(subject)"
              >
                Удалить
              </button>
            </div>
          </article>

          <section class="user-management">
            <h2>Управление пользователями</h2>

            <p v-if="adminUsers.length === 0" class="muted">
              Пользователей пока нет.
            </p>

            <article
              v-for="account in adminUsers"
              :key="account.id"
              class="item user-item"
            >
              <div class="user-details">
                <strong>{{ account.name }}</strong>
                <span>{{ account.email }}</span>
                <small class="muted">
                  {{ account.email_verified_at ? 'Почта подтверждена' : 'Почта не подтверждена' }}
                  <span v-if="account.direction">
                    · {{ account.direction.name }}
                  </span>
                </small>
              </div>

              <label class="role-field">
                Роль
                <select
                  :value="account.role"
                  :disabled="busy || account.id === user.id"
                  @change="updateUserRole(account, $event)"
                >
                  <option
                    v-for="role in availableRoles"
                    :key="role.value"
                    :value="role.value"
                  >
                    {{ role.label }}
                  </option>
                </select>
                <small v-if="account.id === user.id" class="muted">
                  Нельзя изменить собственную роль.
                </small>
              </label>
            </article>
          </section>
        </section>

        <div class="dashboard">
          <section class="dashboard-section">
            <h3>Доступные предметы</h3>

            <p v-if="subjects.length === 0" class="muted">
              Активных предметов пока нет.
            </p>

            <article
              v-for="subject in subjects"
              :key="subject.id"
              class="item"
            >
              <h4>{{ subject.name }}</h4>
              <p v-if="subject.description">{{ subject.description }}</p>
              <p v-if="subject.max_attempts" class="muted">
                Максимум попыток: {{ subject.max_attempts }}
              </p>

              <button :disabled="busy" @click="startAttempt(subject)">
                {{ busy ? 'Подождите…' : 'Начать попытку' }}
              </button>
            </article>
          </section>

          <section class="dashboard-section">
            <h3>{{ isManager ? 'Все попытки' : 'Мои попытки' }}</h3>

            <p v-if="attempts.length === 0" class="muted">
              Попыток пока нет.
            </p>

            <ul v-else class="attempt-list">
              <li v-for="attempt in attempts" :key="attempt.id">
                <button
                  class="attempt-link"
                  :class="{ selected: currentAttempt?.id === attempt.id }"
                  @click="selectAttempt(attempt.id)"
                >
                  <span>
                    {{ attempt.subject?.name || 'Предмет' }}
                    <template v-if="isManager && attempt.user">
                      — {{ attempt.user.name }} ({{ attempt.user.email }})
                    </template>
                    — {{ attempt.status }}
                  </span>
                  <small>
                    {{ formatDate(attempt.started_at) }}
                    <template v-if="attempt.result">
                      · {{ resultSummary(attempt.result) }}
                    </template>
                  </small>
                </button>
              </li>
            </ul>
          </section>

          <section v-if="currentAttempt" class="chat-section">
            <div class="chat-heading">
              <div>
                <h3>{{ currentAttempt.subject?.name || 'Попытка' }}</h3>
                <p class="muted">Статус: {{ currentAttempt.status }}</p>
                <p v-if="isManager && currentAttempt.user" class="muted">
                  Пользователь: {{ currentAttempt.user.name }} · {{ currentAttempt.user.email }}
                </p>
              </div>

              <button
                v-if="user.role === 'user' && currentAttempt.status === 'in_progress'"
                class="secondary-button"
                :disabled="busy"
                @click="completeAttempt"
              >
                Завершить
              </button>
            </div>

            <section v-if="currentAttempt.result" class="result-panel">
              <h4>Результат</h4>
              <p v-if="typeof currentAttempt.result.score === 'number'" class="result-score">
                Итог: {{ Math.round(currentAttempt.result.score * 100) }}%
              </p>
              <p v-if="currentAttempt.result.needs_review" class="muted">
                Требуется дополнительная проверка преподавателем.
              </p>
              <p v-if="currentAttempt.result.comment">
                {{ currentAttempt.result.comment }}
              </p>
              <details>
                <summary>Подробности оценки</summary>
                <pre>{{ formatResult(currentAttempt.result) }}</pre>
              </details>
            </section>

            <div class="messages">
              <p v-if="!currentAttempt.messages?.length" class="muted">
                Сообщений пока нет.
              </p>

              <article
                v-for="chatMessage in currentAttempt.messages"
                :key="chatMessage.id"
                class="chat-message"
                :class="`chat-message--\${chatMessage.role}`"
              >
                <strong>
                  {{ chatMessage.role === 'user'
                    ? (isManager ? currentAttempt.user?.name || 'Пользователь' : 'Вы')
                    : 'Ассистент' }}
                </strong>
                <p>{{ chatMessage.content }}</p>
                <small>{{ formatDate(chatMessage.created_at) }}</small>
              </article>
            </div>

            <form
              v-if="user.role === 'user' && currentAttempt.status === 'in_progress'"
              class="message-form"
              @submit.prevent="sendMessage"
            >
              <label for="attempt-message">Ваш ответ</label>
              <textarea
                id="attempt-message"
                v-model="draftMessage"
                rows="3"
                maxlength="10000"
                placeholder="Введите ответ…"
                required
              />
              <button :disabled="busy || !draftMessage.trim()" type="submit">
                {{ busy ? 'Проверяем…' : 'Отправить ответ' }}
              </button>
            </form>

            <p v-else-if="user.role === 'user' && currentAttempt.status === 'in_progress'" class="muted">
              Попытка ожидает ответа.
            </p>
            <p v-else-if="user.role === 'user'" class="muted">
              Попытка завершена. Отправка сообщений недоступна.
            </p>
            <p v-else class="muted">
              Просмотр попытки доступен только для чтения.
            </p>
          </section>
        </div>

        <button class="logout-button" :disabled="busy" @click="logout">
          {{ busy ? 'Подождите…' : 'Выйти' }}
        </button>
      </template>

      <template v-else>
        <div class="tabs">
          <button
            :class="{ active: mode === 'login' }"
            @click="selectMode('login')"
          >
            Вход
          </button>

          <button
            :class="{ active: mode === 'register' }"
            @click="selectMode('register')"
          >
            Регистрация
          </button>
        </div>

        <form v-if="mode === 'login'" class="auth-form" @submit.prevent="login">
          <label>
            Электронная почта
            <input
              v-model.trim="loginForm.email"
              type="email"
              autocomplete="email"
              required
            >
          </label>

          <label>
            Пароль
            <input
              v-model="loginForm.password"
              type="password"
              autocomplete="current-password"
              required
            >
          </label>

          <button :disabled="busy" type="submit">
            {{ busy ? 'Входим…' : 'Войти' }}
          </button>
        </form>

        <form
          v-else
          class="auth-form"
          @submit.prevent="codeRequested ? verifyRegistration() : requestRegistrationCode()"
        >
          <label>
            Имя
            <input
              v-model.trim="registrationForm.name"
              type="text"
              autocomplete="name"
              required
            >
          </label>

          <label>
            Электронная почта
            <input
              v-model.trim="registrationForm.email"
              type="email"
              autocomplete="email"
              required
            >
          </label>

          <button
            v-if="!codeRequested"
            :disabled="busy"
            type="button"
            @click="requestRegistrationCode"
          >
            {{ busy ? 'Отправляем…' : 'Получить код' }}
          </button>

          <template v-if="codeRequested">
            <label>
              Код из письма
              <input
                v-model.trim="registrationForm.code"
                inputmode="numeric"
                autocomplete="one-time-code"
                required
              >
            </label>

            <label>
              Пароль
              <input
                v-model="registrationForm.password"
                type="password"
                autocomplete="new-password"
                minlength="8"
                required
              >
            </label>

            <label>
              Повторите пароль
              <input
                v-model="registrationForm.password_confirmation"
                type="password"
                autocomplete="new-password"
                minlength="8"
                required
              >
            </label>

            <button :disabled="busy" type="submit">
              {{ busy ? 'Создаём аккаунт…' : 'Подтвердить почту и зарегистрироваться' }}
            </button>
          </template>
        </form>
      </template>

      <p v-if="message" class="message">{{ message }}</p>
      <p v-if="errorMessage" class="error">{{ errorMessage }}</p>
    </section>
  </main>
</template>

<style>
* {
  box-sizing: border-box;
}

body {
  margin: 0;
  font-family: Arial, sans-serif;
  color: #172033;
  background: #f3f5f9;
}

button,
input,
textarea,
select {
  font: inherit;
}

.page {
  min-height: 100vh;
  display: grid;
  place-items: center;
  padding: 24px;
}

.card {
  width: min(100%, 900px);
  padding: 32px;
  border-radius: 16px;
  background: white;
  box-shadow: 0 12px 40px rgb(20 35 60 / 10%);
}

h1 {
  margin-top: 0;
  font-size: 26px;
}

.tabs {
  display: flex;
  gap: 8px;
  margin: 24px 0;
}

.tabs button {
  flex: 1;
  background: #edf1f7;
  color: #24324a;
}

.tabs button.active {
  background: #263c70;
  color: white;
}

.auth-form,
.subject-form,
.material-upload,
.message-form {
  display: grid;
  gap: 16px;
}

label {
  display: grid;
  gap: 7px;
  font-size: 14px;
}

input,
textarea,
select {
  width: 100%;
  padding: 11px 12px;
  border: 1px solid #cbd3df;
  border-radius: 8px;
  background: white;
}

input[type='checkbox'] {
  width: auto;
}

input[type='file'] {
  padding: 9px;
}

textarea {
  resize: vertical;
}

button {
  padding: 11px 15px;
  border: 0;
  border-radius: 8px;
  background: #263c70;
  color: white;
  cursor: pointer;
}

button:disabled,
select:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.dashboard,
.admin-section {
  display: grid;
  gap: 12px;
}

.admin-section {
  margin-top: 30px;
  padding-top: 20px;
  border-top: 1px solid #e0e5ed;
}

.subject-form {
  padding: 18px;
  border: 1px solid #e0e5ed;
  border-radius: 10px;
  background: #f8f9fb;
}

.subject-form h3 {
  margin: 0;
}

.checkbox-label {
  display: flex;
  align-items: center;
}

.button-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.secondary-button {
  background: #59677e;
}

.danger-button {
  background: #a63838;
}

.admin-item,
.user-item {
  display: grid;
  gap: 12px;
}

.material-upload {
  padding: 14px;
  border: 1px dashed #cbd3df;
  border-radius: 10px;
  background: #f8f9fb;
}

.user-management {
  display: grid;
  gap: 12px;
  margin-top: 20px;
  padding-top: 20px;
  border-top: 1px solid #e0e5ed;
}

.user-details {
  display: grid;
  gap: 5px;
  overflow-wrap: anywhere;
}

.role-field {
  max-width: 320px;
}

.dashboard-section,
.chat-section {
  margin-top: 20px;
}

.item {
  margin: 12px 0;
  padding: 16px;
  border: 1px solid #e0e5ed;
  border-radius: 10px;
}

.item h4 {
  margin: 0 0 8px;
}

.attempt-list {
  display: grid;
  gap: 8px;
  padding: 0;
  list-style: none;
}

.attempt-link {
  width: 100%;
  display: flex;
  justify-content: space-between;
  gap: 16px;
  text-align: left;
  background: #edf1f7;
  color: #24324a;
}

.attempt-link.selected {
  outline: 2px solid #263c70;
}

.attempt-link small {
  color: #5a6475;
}

.chat-section {
  padding-top: 18px;
  border-top: 1px solid #e0e5ed;
}

.chat-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.chat-heading h3 {
  margin-bottom: 4px;
}

.result-panel {
  margin: 16px 0;
  padding: 14px;
  border: 1px solid #e0e5ed;
  border-radius: 10px;
  background: #f8f9fb;
}

.result-panel h4 {
  margin: 0 0 10px;
}

.result-score {
  font-size: 20px;
  font-weight: 700;
  color: #176b3a;
}

.result-panel pre {
  margin: 12px 0 0;
  overflow-x: auto;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.result-panel summary {
  cursor: pointer;
  color: #263c70;
}

.messages {
  display: grid;
  gap: 12px;
  max-height: 420px;
  overflow-y: auto;
  margin: 16px 0;
  padding: 14px;
  border: 1px solid #e0e5ed;
  border-radius: 10px;
  background: #f8f9fb;
}

.chat-message {
  max-width: 85%;
  padding: 12px;
  border: 1px solid #e0e5ed;
  border-radius: 10px;
  background: white;
  overflow-wrap: anywhere;
}

.chat-message--user {
  justify-self: end;
  background: #eaf0ff;
}

.chat-message p {
  margin: 8px 0;
  white-space: pre-wrap;
}

.chat-message small {
  color: #667085;
}

.logout-button {
  margin-top: 20px;
}

.muted {
  color: #667085;
}

.message {
  color: #176b3a;
}

.error {
  color: #b42318;
}

@media (max-width: 600px) {
  .card {
    padding: 22px;
  }

  .chat-heading,
  .attempt-link {
    align-items: flex-start;
    flex-direction: column;
  }

  .chat-message {
    max-width: 100%;
  }
}
</style>