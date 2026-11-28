<script setup>
const config = useRuntimeConfig()

const mode = ref('login')
const user = ref(null)
const subjects = ref([])
const attempts = ref([])
const currentAttempt = ref(null)
const draftMessage = ref('')
const busy = ref(false)
const message = ref('')
const errorMessage = ref('')
const codeRequested = ref(false)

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
  const [subjectResult, attemptResult] = await Promise.all([
    apiRequest('/api/subjects'),
    apiRequest('/api/attempts'),
  ])

  subjects.value = subjectResult.data
  attempts.value = attemptResult.data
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
    const result = await apiRequest(
      `/api/attempts/${currentAttempt.value.id}/messages`,
      {
        method: 'POST',
        body: { content },
      },
    )

    currentAttempt.value.messages = [
      ...(currentAttempt.value.messages || []),
      result.data,
    ]
    draftMessage.value = ''
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    busy.value = false
  }
}

async function completeAttempt() {
  if (!currentAttempt.value || busy.value) return

  const confirmed = window.confirm('Завершить попытку? После этого отправлять сообщения будет нельзя.')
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

onMounted(async () => {
  try {
    const result = await apiRequest('/api/me')
    user.value = result.data
    await loadDashboard()
  } catch {
    // Пользователь не авторизован — показываем форму входа.
  }
})
</script>

<template>
  <main class="page">
    <section class="card">
      <h1>AI Assessment Platform</h1>

      <template v-if="user">
        <h2>Здравствуйте, {{ user.name }}!</h2>
        <p>Вы вошли как <strong>{{ user.role }}</strong>.</p>
        <p>{{ user.email }}</p>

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
            <h3>Мои попытки</h3>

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
                    — {{ attempt.status }}
                  </span>
                  <small>{{ formatDate(attempt.started_at) }}</small>
                </button>
              </li>
            </ul>
          </section>

          <section v-if="currentAttempt" class="chat-section">
            <div class="chat-heading">
              <div>
                <h3>{{ currentAttempt.subject?.name || 'Попытка' }}</h3>
                <p class="muted">
                  Статус: {{ currentAttempt.status }}
                </p>
              </div>

              <button
                v-if="currentAttempt.status === 'in_progress'"
                class="secondary-button"
                :disabled="busy"
                @click="completeAttempt"
              >
                Завершить
              </button>
            </div>

            <div class="messages">
              <p v-if="!currentAttempt.messages?.length" class="muted">
                Сообщений пока нет. Отправьте первый ответ.
              </p>

              <article
                v-for="chatMessage in currentAttempt.messages"
                :key="chatMessage.id"
                class="chat-message"
                :class="`chat-message--\${chatMessage.role}`"
              >
                <strong>
                  {{ chatMessage.role === 'user' ? 'Вы' : 'Ассистент' }}
                </strong>
                <p>{{ chatMessage.content }}</p>
                <small>{{ formatDate(chatMessage.created_at) }}</small>
              </article>
            </div>

            <form
              v-if="currentAttempt.status === 'in_progress'"
              class="message-form"
              @submit.prevent="sendMessage"
            >
              <label for="attempt-message">Ваше сообщение</label>
              <textarea
                id="attempt-message"
                v-model="draftMessage"
                rows="3"
                maxlength="10000"
                placeholder="Введите ответ…"
                required
              />
              <button :disabled="busy || !draftMessage.trim()" type="submit">
                {{ busy ? 'Отправляем…' : 'Отправить' }}
              </button>
            </form>

            <p v-else class="muted">
              Попытка завершена. Отправка сообщений недоступна.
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
textarea {
  font: inherit;
}

.page {
  min-height: 100vh;
  display: grid;
  place-items: center;
  padding: 24px;
}

.card {
  width: min(100%, 780px);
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
textarea {
  width: 100%;
  padding: 11px 12px;
  border: 1px solid #cbd3df;
  border-radius: 8px;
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

button:disabled {
  opacity: 0.6;
  cursor: wait;
}

.dashboard {
  display: grid;
  gap: 12px;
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

.secondary-button {
  background: #59677e;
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
  border-radius: 10px;
  background: white;
  border: 1px solid #e0e5ed;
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