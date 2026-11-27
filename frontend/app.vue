<script setup>
const config = useRuntimeConfig()

const mode = ref('login')
const user = ref(null)
const subjects = ref([])
const attempts = ref([])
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

async function startAttempt(subject) {
  busy.value = true
  message.value = ''
  errorMessage.value = ''

  try {
    await apiRequest(`/api/subjects/\${subject.id}/attempts`, {
      method: 'POST',
    })

    await loadDashboard()
    message.value = 'Попытка создана.'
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

        <section class="dashboard-section">
          <h3>Доступные предметы</h3>

          <p v-if="subjects.length === 0">
            Активных предметов пока нет.
          </p>

          <article
            v-for="subject in subjects"
            :key="subject.id"
            class="item"
          >
            <h4>{{ subject.name }}</h4>
            <p v-if="subject.description">{{ subject.description }}</p>
            <button :disabled="busy" @click="startAttempt(subject)">
              {{ busy ? 'Подождите…' : 'Начать попытку' }}
            </button>
          </article>
        </section>

        <section class="dashboard-section">
          <h3>Мои попытки</h3>

          <p v-if="attempts.length === 0">
            Попыток пока нет.
          </p>

          <ul v-else class="attempt-list">
            <li v-for="attempt in attempts" :key="attempt.id">
              {{ attempt.subject?.name || 'Предмет' }}
              — {{ attempt.status }}
              — {{ new Date(attempt.started_at).toLocaleString('ru-RU') }}
            </li>
          </ul>
        </section>

        <button :disabled="busy" @click="logout">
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

        <form v-if="mode === 'login'" @submit.prevent="login">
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

.page {
  min-height: 100vh;
  display: grid;
  place-items: center;
  padding: 24px;
}

.card {
  width: min(100%, 520px);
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

form {
  display: grid;
  gap: 16px;
}

label {
  display: grid;
  gap: 7px;
  font-size: 14px;
}

input {
  width: 100%;
  padding: 11px 12px;
  border: 1px solid #cbd3df;
  border-radius: 8px;
  font: inherit;
}

button {
  padding: 12px 16px;
  border: 0;
  border-radius: 8px;
  background: #263c70;
  color: white;
  font: inherit;
  cursor: pointer;
}

button:disabled {
  opacity: 0.6;
  cursor: wait;
}

.dashboard-section {
  margin-top: 28px;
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
  padding-left: 20px;
}

.attempt-list li {
  margin: 8px 0;
}

.message {
  color: #176b3a;
}

.error {
  color: #b42318;
}
</style>