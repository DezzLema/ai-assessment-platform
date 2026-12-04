<script setup>
const config = useRuntimeConfig()
const route = useRoute()
const router = useRouter()

const activeTheme = computed(() => route.query.brand === 'vt' ? 'vt' : 'ritg')
const brandTitle = computed(() =>
  activeTheme.value === 'vt' ? 'Вычислительная техника' : 'РИТГ',
)

async function selectTheme(theme) {
  await router.replace({
    path: route.path,
    query: { ...route.query, brand: theme },
  })
}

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
    await apiRequest(`/api/attempts/${attemptId}/complete`, { method: 'POST' })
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
    if (!file) errorMessage.value = 'Выберите файл учебного материала.'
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
    message.value = subject.is_active ? 'Предмет деактивирован.' : 'Предмет активирован.'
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
    await apiRequest(`/api/admin/subjects/${subject.id}`, { method: 'DELETE' })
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
    return result.needs_review ? `${score}, нужна проверка` : score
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
    // Неавторизованный пользователь увидит форму входа.
  }
})
</script>

<template>
  <main class="page" :class="`theme-${activeTheme}`">
    <section class="card">
      <header class="brand-header">
        <div class="brand-lockup">
          <div class="brand-mark" aria-hidden="true">
            {{ activeTheme === 'ritg' ? 'Р' : 'ВТ' }}
          </div>

          <div class="brand-copy">
            <p class="brand-kicker">Образовательная платформа</p>
            <h1>{{ brandTitle }}</h1>
            <p class="brand-subtitle">Платформа оценки знаний</p>
          </div>
        </div>

        <nav class="theme-switch" aria-label="Выбор оформления">
          <button
            type="button"
            class="theme-button"
            :class="{ active: activeTheme === 'ritg' }"
            :aria-pressed="activeTheme === 'ritg'"
            @click="selectTheme('ritg')"
          >
            РИТГ
          </button>
          <button
            type="button"
            class="theme-button"
            :class="{ active: activeTheme === 'vt' }"
            :aria-pressed="activeTheme === 'vt'"
            @click="selectTheme('vt')"
          >
            Вычислительная техника
          </button>
        </nav>
      </header>

      <template v-if="user">
        <div class="welcome-block">
          <div>
            <p class="section-kicker">Личный кабинет</p>
            <h2>Здравствуйте, {{ user.name }}!</h2>
            <p>Вы вошли как <strong>{{ roleLabel(user.role) }}</strong>.</p>
          </div>
          <p class="user-email">{{ user.email }}</p>
        </div>

        <section v-if="user.role === 'admin'" class="admin-section">
          <div class="section-heading">
            <span class="section-number">01</span>
            <div>
              <p class="section-kicker">Рабочая область</p>
              <h2>Управление предметами</h2>
            </div>
          </div>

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

          <h3 class="subsection-title">Все предметы</h3>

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
              <p v-else class="muted">Учебный материал ещё не загружен.</p>
            </div>

            <form class="material-upload" @submit.prevent="uploadMaterial(subject)">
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
                type="button"
                :disabled="busy"
                @click="editSubject(subject)"
              >
                Изменить
              </button>
              <button
                class="secondary-button"
                type="button"
                :disabled="busy"
                @click="toggleSubject(subject)"
              >
                {{ subject.is_active ? 'Деактивировать' : 'Активировать' }}
              </button>
              <button
                class="danger-button"
                type="button"
                :disabled="busy"
                @click="deleteSubject(subject)"
              >
                Удалить
              </button>
            </div>
          </article>

          <section class="user-management">
            <div class="section-heading">
              <span class="section-number">02</span>
              <div>
                <p class="section-kicker">Доступ и роли</p>
                <h2>Управление пользователями</h2>
              </div>
            </div>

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
                  <span v-if="account.direction"> · {{ account.direction.name }}</span>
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
            <div class="section-heading">
              <span class="section-number">03</span>
              <div>
                <p class="section-kicker">Учебный каталог</p>
                <h2>Доступные предметы</h2>
              </div>
            </div>

            <p v-if="subjects.length === 0" class="muted">
              Активных предметов пока нет.
            </p>

            <article
              v-for="subject in subjects"
              :key="subject.id"
              class="item subject-card"
            >
              <div>
                <h3>{{ subject.name }}</h3>
                <p v-if="subject.description">{{ subject.description }}</p>
                <p v-if="subject.max_attempts" class="muted">
                  Максимум попыток: {{ subject.max_attempts }}
                </p>
              </div>
              <button type="button" :disabled="busy" @click="startAttempt(subject)">
                {{ busy ? 'Подождите…' : 'Начать попытку' }}
              </button>
            </article>
          </section>

          <section class="dashboard-section">
            <div class="section-heading">
              <span class="section-number">04</span>
              <div>
                <p class="section-kicker">История</p>
                <h2>{{ isManager ? 'Все попытки' : 'Мои попытки' }}</h2>
              </div>
            </div>

            <p v-if="attempts.length === 0" class="muted">
              Попыток пока нет.
            </p>

            <ul v-else class="attempt-list">
              <li v-for="attempt in attempts" :key="attempt.id">
                <button
                  type="button"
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
                <p class="section-kicker">Текущая попытка</p>
                <h2>{{ currentAttempt.subject?.name || 'Попытка' }}</h2>
                <p class="muted">Статус: {{ currentAttempt.status }}</p>
                <p v-if="isManager && currentAttempt.user" class="muted">
                  Пользователь: {{ currentAttempt.user.name }} · {{ currentAttempt.user.email }}
                </p>
              </div>
              <button
                v-if="user.role === 'user' && currentAttempt.status === 'in_progress'"
                class="secondary-button"
                type="button"
                :disabled="busy"
                @click="completeAttempt"
              >
                Завершить
              </button>
            </div>

            <section v-if="currentAttempt.result" class="result-panel">
              <h3>Результат</h3>
              <p
                v-if="typeof currentAttempt.result.score === 'number'"
                class="result-score"
              >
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
                :class="`chat-message--${chatMessage.role}`"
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

            <p
              v-else-if="user.role === 'user' && currentAttempt.status === 'in_progress'"
              class="muted"
            >
              Попытка ожидает ответа.
            </p>
            <p v-else-if="user.role === 'user'" class="muted">
              Попытка завершена. Отправка сообщений недоступна.
            </p>
            <p v-else class="muted">Просмотр попытки доступен только для чтения.</p>
          </section>
        </div>

        <button class="logout-button" type="button" :disabled="busy" @click="logout">
          {{ busy ? 'Подождите…' : 'Выйти' }}
        </button>
      </template>

      <template v-else>
        <section class="auth-panel">
          <div class="section-heading">
            <span class="section-number">ВХОД</span>
            <div>
              <p class="section-kicker">Личный кабинет</p>
              <h2>{{ mode === 'login' ? 'Вход в систему' : 'Регистрация' }}</h2>
            </div>
          </div>

          <div class="tabs">
            <button
              type="button"
              :class="{ active: mode === 'login' }"
              @click="selectMode('login')"
            >
              Вход
            </button>
            <button
              type="button"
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
        </section>
      </template>

      <p v-if="message" class="message" role="status">{{ message }}</p>
      <p v-if="errorMessage" class="error" role="alert">{{ errorMessage }}</p>

      <footer class="page-footer">
        <span>{{ brandTitle }}</span>
        <span>Платформа оценки знаний</span>
      </footer>
    </section>
  </main>
</template>

<style>
* {
  box-sizing: border-box;
}

:root {
  color-scheme: light;
}

body {
  margin: 0;
  min-width: 320px;
  font-family: Inter, "Segoe UI", Roboto, Arial, sans-serif;
  color: #263746;
  background: #f1f6fa;
}

button,
input,
textarea,
select {
  font: inherit;
}

button {
  border: 0;
  cursor: pointer;
  transition:
    transform 150ms ease,
    background-color 150ms ease,
    box-shadow 150ms ease,
    opacity 150ms ease;
}

button:not(:disabled):hover {
  transform: translateY(-1px);
}

button:disabled,
select:disabled {
  opacity: 0.58;
  cursor: not-allowed;
}

.page {
  --page-bg: #f2f8fc;
  --surface: #fff;
  --surface-soft: #f8fbfd;
  --surface-accent: #eaf5fb;
  --text: #243746;
  --muted: #6d7e8c;
  --border: #dce8ef;
  --primary: #287eaa;
  --primary-hover: #1c688f;
  --accent: #64b9d2;
  --accent-soft: #e0f2f8;
  --danger: #a94750;
  --shadow: 0 24px 70px rgb(39 91 119 / 10%);

  min-height: 100vh;
  display: grid;
  place-items: start center;
  padding: 42px 22px;
  color: var(--text);
  background:
    radial-gradient(ellipse at 7% 0%, rgb(95 183 213 / 14%), transparent 35%),
    radial-gradient(ellipse at 100% 28%, rgb(70 144 184 / 8%), transparent 32%),
    var(--page-bg);
}

/* РИТГ: более светлая, воздушная подача с голубыми градиентами. */
.page.theme-ritg {
  --page-bg: #f2f8fc;
  --surface-accent: #eaf6fc;
  --primary: #2782b1;
  --primary-hover: #1c6d99;
  --accent: #69bfd9;
  --accent-soft: #e2f4fa;

  background:
    radial-gradient(ellipse at 8% 0%, rgb(105 191 217 / 18%), transparent 36%),
    radial-gradient(ellipse at 100% 24%, rgb(39 130 177 / 8%), transparent 33%),
    var(--page-bg);
}

/* ВТ: та же светлая гамма, но более строгие тёмно-синие акценты. */
.page.theme-vt {
  --page-bg: #f1f6fa;
  --surface: #fff;
  --surface-soft: #f7fafc;
  --surface-accent: #e8f1f7;
  --text: #203447;
  --muted: #687b8c;
  --border: #d7e2eb;
  --primary: #245c82;
  --primary-hover: #19496c;
  --accent: #5798b5;
  --accent-soft: #e2eff5;
  --danger: #a94750;
  --shadow: 0 24px 70px rgb(29 66 96 / 10%);

  background:
    linear-gradient(135deg, rgb(34 87 125 / 4%) 25%, transparent 25%) 0 0 / 28px 28px,
    var(--page-bg);
}

.card {
  position: relative;
  width: min(100%, 1040px);
  padding: 34px;
  overflow: hidden;
  border: 1px solid var(--border);
  border-radius: 22px;
  background: var(--surface);
  box-shadow: var(--shadow);
}

.card::before {
  position: absolute;
  inset: 0 0 auto;
  height: 4px;
  background: linear-gradient(90deg, var(--primary), var(--accent));
  content: "";
}

.brand-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 24px;
  padding: 8px 0 26px;
  border-bottom: 1px solid var(--border);
}

.brand-lockup {
  display: flex;
  align-items: center;
  gap: 16px;
  min-width: 0;
}

.brand-mark {
  width: 58px;
  height: 58px;
  display: grid;
  flex: 0 0 auto;
  place-items: center;
  border: 1px solid rgb(255 255 255 / 55%);
  border-radius: 16px;
  color: #fff;
  background: linear-gradient(145deg, var(--primary), var(--accent));
  box-shadow: 0 7px 18px color-mix(in srgb, var(--primary) 18%, transparent);
  font-size: 20px;
  font-weight: 800;
}

.theme-vt .brand-mark {
  border-radius: 10px;
  background: var(--primary);
}

.brand-copy {
  min-width: 0;
}

.brand-kicker,
.section-kicker {
  margin: 0 0 5px;
  color: var(--accent);
  font-size: 11px;
  font-weight: 800;
  letter-spacing: 0.12em;
  line-height: 1.4;
  text-transform: uppercase;
}

.brand-copy h1 {
  margin: 0;
  color: var(--primary);
  font-size: clamp(23px, 4vw, 31px);
  font-weight: 750;
  letter-spacing: -0.04em;
  line-height: 1.15;
}

.brand-subtitle {
  margin: 6px 0 0;
  color: var(--muted);
  font-size: 13px;
}

.theme-switch {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 6px;
  padding: 5px;
  border: 1px solid var(--border);
  border-radius: 11px;
  background: var(--surface-soft);
}

.theme-button {
  padding: 9px 12px;
  border-radius: 7px;
  color: var(--muted);
  background: transparent;
  font-size: 12px;
  font-weight: 700;
}

.theme-button.active {
  color: #fff;
  background: var(--primary);
}

.welcome-block {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin: 25px 0 8px;
  padding: 19px 21px;
  border: 1px solid var(--border);
  border-radius: 14px;
  background: linear-gradient(105deg, var(--surface-accent), var(--surface-soft) 75%);
}

.welcome-block h2 {
  margin: 0 0 7px;
  font-size: 20px;
  letter-spacing: -0.025em;
}

.welcome-block p {
  margin: 4px 0;
}

.user-email {
  color: var(--muted);
  font-size: 13px;
  overflow-wrap: anywhere;
}

.admin-section,
.dashboard {
  display: grid;
  gap: 19px;
}

.admin-section {
  margin-top: 29px;
  padding-top: 25px;
  border-top: 1px solid var(--border);
}

.section-heading {
  display: flex;
  align-items: center;
  gap: 12px;
  margin: 3px 0;
}

.section-heading h2 {
  margin: 0;
  font-size: 19px;
  letter-spacing: -0.025em;
}

.section-number {
  min-width: 42px;
  height: 42px;
  display: grid;
  place-items: center;
  border: 1px solid var(--border);
  border-radius: 11px;
  color: var(--primary);
  background: var(--surface-accent);
  font-size: 11px;
  font-weight: 800;
}

.section-kicker {
  margin-bottom: 3px;
}

.subject-form,
.auth-form,
.material-upload,
.message-form {
  display: grid;
  gap: 14px;
}

.subject-form {
  padding: 20px;
  border: 1px solid var(--border);
  border-radius: 14px;
  background: var(--surface-soft);
}

.subject-form h3,
.subsection-title {
  margin: 0;
  font-size: 16px;
}

label {
  display: grid;
  gap: 7px;
  color: var(--text);
  font-size: 13px;
  font-weight: 650;
}

input,
textarea,
select {
  width: 100%;
  min-height: 42px;
  padding: 10px 12px;
  border: 1px solid var(--border);
  border-radius: 8px;
  outline: none;
  color: var(--text);
  background: #fff;
}

input:focus,
textarea:focus,
select:focus {
  border-color: var(--accent);
  box-shadow: 0 0 0 3px color-mix(in srgb, var(--accent) 17%, transparent);
}

input[type="checkbox"] {
  width: 17px;
  min-height: 17px;
  height: 17px;
  accent-color: var(--primary);
}

input[type="file"] {
  padding: 8px;
  font-size: 13px;
}

textarea {
  resize: vertical;
}

button:not(.attempt-link):not(.theme-button) {
  min-height: 41px;
  padding: 10px 15px;
  border-radius: 8px;
  color: #fff;
  background: var(--primary);
  font-weight: 700;
}

button:not(.attempt-link):not(.theme-button):not(:disabled):hover {
  background: var(--primary-hover);
  box-shadow: 0 5px 14px color-mix(in srgb, var(--primary) 18%, transparent);
}

.tabs {
  display: flex;
  gap: 6px;
  margin: 19px 0;
  padding: 5px;
  border: 1px solid var(--border);
  border-radius: 10px;
  background: var(--surface-soft);
}

.tabs button {
  flex: 1;
  color: var(--muted) !important;
  background: transparent !important;
  box-shadow: none !important;
}

.tabs button.active {
  color: #fff !important;
  background: var(--primary) !important;
}

.checkbox-label {
  display: flex;
  align-items: center;
  gap: 9px;
}

.button-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.secondary-button {
  color: var(--primary) !important;
  background: var(--surface-accent) !important;
}

.secondary-button:not(:disabled):hover {
  background: var(--accent-soft) !important;
}

.danger-button {
  background: var(--danger) !important;
}

.item {
  margin: 0;
  padding: 17px;
  border: 1px solid var(--border);
  border-radius: 12px;
  background: var(--surface);
  transition:
    border-color 150ms ease,
    box-shadow 150ms ease;
}

.item:hover {
  border-color: color-mix(in srgb, var(--accent) 55%, var(--border));
  box-shadow: 0 6px 20px color-mix(in srgb, var(--primary) 6%, transparent);
}

.item h4 {
  margin: 0 0 8px;
  font-size: 16px;
}

.item p {
  line-height: 1.5;
}

.admin-item,
.user-item {
  display: grid;
  gap: 13px;
}

.material-upload {
  padding: 14px;
  border: 1px dashed color-mix(in srgb, var(--accent) 55%, var(--border));
  border-radius: 11px;
  background: var(--surface-soft);
}

.material-upload small {
  font-weight: 400;
  line-height: 1.45;
}

.user-management {
  display: grid;
  gap: 12px;
  margin-top: 12px;
  padding-top: 23px;
  border-top: 1px solid var(--border);
}

.user-details {
  display: grid;
  gap: 5px;
  overflow-wrap: anywhere;
}

.role-field {
  max-width: 340px;
}

.dashboard {
  margin-top: 29px;
}

.dashboard-section {
  display: grid;
  gap: 12px;
}

.subject-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
  padding: 19px;
}

.subject-card h3 {
  margin: 0 0 7px;
  color: var(--primary);
  font-size: 17px;
}

.subject-card p {
  margin: 5px 0;
}

.attempt-list {
  display: grid;
  gap: 8px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.attempt-link {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 15px;
  padding: 12px 14px;
  border: 1px solid var(--border);
  border-radius: 9px;
  color: var(--text);
  background: var(--surface-soft);
  text-align: left;
}

.attempt-link:hover,
.attempt-link.selected {
  border-color: var(--accent);
  background: var(--surface-accent);
}

.attempt-link span {
  overflow-wrap: anywhere;
}

.attempt-link small {
  flex: 0 0 auto;
  color: var(--muted);
  font-size: 11px;
}

.chat-section {
  margin-top: 6px;
  padding-top: 23px;
  border-top: 1px solid var(--border);
}

.chat-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.chat-heading h2 {
  margin: 0 0 7px;
  font-size: 20px;
}

.chat-heading p {
  margin: 4px 0;
}

.result-panel {
  margin: 15px 0;
  padding: 16px;
  border: 1px solid color-mix(in srgb, var(--accent) 42%, var(--border));
  border-radius: 12px;
  background: var(--surface-accent);
}

.result-panel h3 {
  margin: 0 0 9px;
  font-size: 16px;
}

.result-score {
  color: var(--primary);
  font-size: 20px;
  font-weight: 800;
}

.result-panel pre {
  margin: 12px 0 0;
  overflow-x: auto;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.result-panel summary {
  cursor: pointer;
  color: var(--primary);
  font-weight: 700;
}

.messages {
  display: grid;
  gap: 11px;
  max-height: 420px;
  overflow-y: auto;
  margin: 16px 0;
  padding: 14px;
  border: 1px solid var(--border);
  border-radius: 12px;
  background: var(--surface-soft);
}

.chat-message {
  max-width: 84%;
  padding: 12px 14px;
  border: 1px solid var(--border);
  border-radius: 11px 11px 11px 4px;
  background: #fff;
  overflow-wrap: anywhere;
}

.chat-message--user {
  justify-self: end;
  border-color: color-mix(in srgb, var(--accent) 35%, var(--border));
  border-radius: 11px 11px 4px 11px;
  background: var(--surface-accent);
}

.chat-message p {
  margin: 8px 0;
  line-height: 1.5;
  white-space: pre-wrap;
}

.chat-message small {
  color: var(--muted);
}

.message-form {
  padding: 16px;
  border: 1px solid var(--border);
  border-radius: 12px;
  background: var(--surface-soft);
}

.auth-panel {
  max-width: 560px;
  margin: 28px auto 8px;
  padding: 22px;
  border: 1px solid var(--border);
  border-radius: 15px;
  background: var(--surface-soft);
}

.auth-form {
  margin-top: 17px;
}

.logout-button {
  margin-top: 25px;
}

.muted {
  color: var(--muted);
  font-weight: 400;
}

.message,
.error {
  margin: 19px 0 0;
  padding: 11px 13px;
  border: 1px solid;
  border-radius: 9px;
  overflow-wrap: anywhere;
}

.message {
  border-color: #b8ddc7;
  color: #216844;
  background: #f0f8f3;
}

.error {
  border-color: color-mix(in srgb, var(--danger) 30%, white);
  color: var(--danger);
  background: color-mix(in srgb, var(--danger) 5%, white);
}

.page-footer {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  margin-top: 28px;
  padding-top: 15px;
  border-top: 1px solid var(--border);
  color: var(--muted);
  font-size: 11px;
}

@media (max-width: 720px) {
  .page {
    padding: 20px 12px;
  }

  .card {
    padding: 23px 18px;
    border-radius: 17px;
  }

  .brand-header {
    align-items: flex-start;
    flex-direction: column;
    gap: 16px;
  }

  .theme-switch {
    width: 100%;
  }

  .theme-button {
    flex: 1;
  }

  .welcome-block {
    align-items: flex-start;
    flex-direction: column;
  }

  .subject-card,
  .attempt-link {
    align-items: flex-start;
    flex-direction: column;
  }

  .subject-card button {
    width: 100%;
  }

  .attempt-link small {
    white-space: normal;
  }

  .chat-heading {
    align-items: flex-start;
    flex-direction: column;
  }

  .chat-message {
    max-width: 100%;
  }

  .page-footer {
    flex-direction: column;
    gap: 5px;
  }
}

@media (max-width: 430px) {
  .brand-lockup {
    align-items: flex-start;
    gap: 11px;
  }

  .brand-mark {
    width: 50px;
    height: 50px;
    border-radius: 12px;
    font-size: 18px;
  }

  .theme-switch {
    flex-direction: column;
  }

  .section-heading h2 {
    font-size: 17px;
  }

  .button-row > button {
    flex: 1 1 auto;
  }
}
</style>
