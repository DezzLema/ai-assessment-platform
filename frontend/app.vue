<script setup>
const config = useRuntimeConfig()

/*
|--------------------------------------------------------------------------
| Бренд
|--------------------------------------------------------------------------
| Бренд фиксируется на развёртывание: NUXT_PUBLIC_BRAND (по умолчанию ritg).
| RITG и ВТ — два независимых развёртывания; в UI и по URL бренд не меняется.
*/
const BRAND_CODES = ['ritg', 'vt']

const BRAND_PRESETS = {
  ritg: {
    mark: 'Р',
    title: 'РИТГ',
    kicker: 'Образовательная платформа',
    subtitle: 'Платформа оценки знаний',
    labels: {
      audience: 'Сотрудник',
      staffRole: 'Преподаватель',
      participant: 'Сотрудник',
      exam: 'Аттестация',
      examGenitive: 'аттестации',
      examDative: 'аттестации',
      examAccusative: 'аттестацию',
      examAction: 'Начать аттестацию',
      subject: 'Аттестация',
      subjectsDative: 'аттестациям',
      catalog: 'Аттестации',
      participants: 'Сотрудники',
    },
  },
  vt: {
    mark: 'ВТ',
    title: 'Вычислительная техника',
    kicker: 'Кафедра вычислительной техники',
    subtitle: 'Платформа оценки знаний',
    labels: {
      audience: 'Студент',
      staffRole: 'Преподаватель',
      participant: 'Студент',
      exam: 'Экзамен',
      examGenitive: 'экзамена',
      examDative: 'экзамену',
      examAccusative: 'экзамен',
      examAction: 'Начать экзамен',
      subject: 'Дисциплина',
      subjectsDative: 'дисциплинам',
      catalog: 'Дисциплины',
      participants: 'Студенты',
    },
  },
}

function normalizeBrand(value) {
  const code = String(value ?? '').trim().toLowerCase()
  return BRAND_CODES.includes(code) ? code : 'ritg'
}

const brandCode = normalizeBrand(config.public.brand)

// Тема: явный переключатель, по умолчанию — системная настройка.
const THEME_STORAGE_KEY = 'aiplat.theme'
const themeMode = ref('light')

function preferredTheme() {
  try {
    const saved = window.localStorage.getItem(THEME_STORAGE_KEY)
    if (saved === 'light' || saved === 'dark') return saved
  } catch {
    // ignore
  }

  return typeof window !== 'undefined'
    && window.matchMedia?.('(prefers-color-scheme: dark)')?.matches
    ? 'dark'
    : 'light'
}

function toggleTheme() {
  themeMode.value = themeMode.value === 'dark' ? 'light' : 'dark'

  try {
    window.localStorage.setItem(THEME_STORAGE_KEY, themeMode.value)
  } catch {
    // ignore
  }
}
const brand = computed(() => BRAND_PRESETS[brandCode])
const labels = computed(() => brand.value.labels)

/*
|--------------------------------------------------------------------------
| Состояние экранов
|--------------------------------------------------------------------------
*/
const mode = ref('login')
const user = ref(null)
const subjects = ref([])
const attempts = ref([])
const busy = ref(false)
const message = ref('')
const errorMessage = ref('')
const codeRequested = ref(false)
const registrationDebugCode = ref('')
const refreshing = ref(false)
const lastSyncedAt = ref(null)
const syncError = ref('')

const adminSubjects = ref([])
const adminUsers = ref([])
const adminDirections = ref([])
const adminAi = ref({ models: [], settings: [], prompts: [] })
const aiModelsLoading = ref(false)
const aiStatus = ref('')
const aiError = ref('')
const adminQuestions = ref([])
const adminMaterials = ref([])
const questionsSubjectId = ref('')
const materialsSubjectId = ref('')
const questionsAssessmentId = ref('')
const materialsAssessmentId = ref('')
const assessmentDialogOpen = ref(false)
const assessmentSaving = ref(false)
const assessmentFormError = ref('')
const assessmentChoices = reactive({})
const disciplineAssessments = ref([])
const disciplineAssessmentId = ref('')
const aiGenerateCount = ref(3)
const aiGenerateNote = ref('')
const generation = ref(null)
const generationCollapsed = ref(false)
const generationWarning = ref('')

// Навигация по экранам в стиле Android: один экран — одна задача.
const screen = ref('home')
const profile = ref(null)
const profileLoading = ref(false)
const profileSaving = ref(false)
const passwordSaving = ref(false)
const passwordForm = reactive({ current_password: '', password: '', password_confirmation: '' })
const profileName = ref('')
const profileDirection = ref('')
const deleteAccountBusy = ref(false)
const deleteAccountArmed = ref(false)

// Карточка дисциплины: материалы и история по выбранному предмету.
const adminMaterialsMeta = ref({ chunks: 0 })
const materialsMeta = ref({ chunks: 0 })
const userSearch = ref('')
const userDialogOpen = ref(false)
const subjectDialogOpen = ref(false)
const questionsDialogOpen = ref(false)
const discipline = ref(null)
const disciplineMaterials = ref([])
const disciplineLoading = ref(false)
let generationTimer = null

const generationActive = computed(() => {
  const status = generation.value?.status
  return status === 'queued' || status === 'running'
})

const generationPercent = computed(() => {
  const job = generation.value
  if (!job || !job.requested) return 0
  return Math.min(100, Math.round((Number(job.created || 0) / Number(job.requested)) * 100))
})

const generationLabel = computed(() => {
  const job = generation.value
  if (!job) return ''

  const created = Number(job.created || 0)
  const requested = Number(job.requested || 0)

  if (job.status === 'queued') return 'Задача в очереди…'
  if (job.status === 'running') return `Создано ${created} из ${requested}`
  if (job.status === 'done') return `Готово: добавлено ${created}`
  if (job.status === 'failed') return job.error || 'Не удалось сгенерировать вопросы'
  if (job.status === 'cancelled') return 'Генерация отменена'

  return ''
})
const editingSubjectId = ref(null)
const editingUserId = ref(null)
const userAccessDenied = ref(false)

const directions = ref([])
const directionsMode = ref('uuid')

const attemptsLoading = ref(false)
const attemptsError = ref('')
const attemptsMeta = reactive({ total: 0, currentPage: 1, lastPage: 1 })

const attemptFilters = reactive({
  subject_id: '',
  status: '',
  user_id: '',
  from: '',
  to: '',
})

const attemptStatusOptions = [
  { value: 'in_progress', label: 'Идёт' },
  { value: 'graded', label: 'Проверена' },
  { value: 'submitted', label: 'Отправлена' },
  { value: 'expired', label: 'Истекла' },
  { value: 'abandoned', label: 'Прервана' },
]

const materialFiles = reactive({})
const materialInputKeys = reactive({})
const bankMaterialFiles = reactive({})
const bankMaterialInputKeys = reactive({})

// Интервал фонового обновления: данные пишут ещё и Android/iOS,
// поэтому вкладка админки сама подтягивает изменения с сервера.
const REFRESH_INTERVAL_MS = 25000
let autoRefreshTimer = null

const lastSyncLabel = computed(() =>
  lastSyncedAt.value ? lastSyncedAt.value.toLocaleTimeString('ru-RU') : '',
)

const isManager = computed(() => ['admin', 'staff'].includes(user.value?.role))
const isAdmin = computed(() => user.value?.role === 'admin')

// RITG в Android показывает на входе/регистрации центрированную
// BrandAuthHeader, а на каталоге — navy-баннер BrandHeaderBanner.
// Остальные экраны сохраняют обычную web-шапку.
const headerCopy = computed(() => {
  if (brandCode !== 'ritg') {
    return {
      kicker: brand.value.kicker,
      title: brand.value.title,
      subtitle: brand.value.subtitle,
    }
  }

  if (!user.value) {
    return {
      kicker: 'Russian IT Group',
      title: 'ООО «РИТГ»',
      subtitle: 'Корпоративная система оценки компетенций',
    }
  }

  if (!isManager.value && screen.value === 'home') {
    return {
      kicker: 'Russian IT Group • Аттестация',
      title: 'Оценка технических компетенций специалистов',
      subtitle: 'Выберите модуль для прохождения тестирования с ИИ-ассистентом РИТГ',
    }
  }

  return {
    kicker: brand.value.kicker,
    title: brand.value.title,
    subtitle: brand.value.subtitle,
  }
})

const ritgAuthHeader = computed(() => brandCode === 'ritg' && !user.value)
const ritgBannerHeader = computed(
  () => brandCode === 'ritg' && !!user.value && !isManager.value && screen.value === 'home',
)

const sectionNo = computed(() => (isManager.value
  ? { subjects: '01', users: '02', bank: '03', catalog: '04', stats: '05', attempts: '06' }
  : { catalog: '01', stats: '', attempts: '02' }))

const loginForm = reactive({
  email: '',
  password: '',
})

const loginPasswordVisible = ref(false)
const registrationPasswordVisible = ref(false)

const registrationForm = reactive({
  consent: false,
  name: '',
  email: '',
  code: '',
  password: '',
  password_confirmation: '',
  direction_id: '',
})

const subjectForm = reactive({
  name: '',
  description: '',
  is_active: true,
  max_attempts: '',
  status: 'published',
  available_from: '',
  available_until: '',
  duration_minutes: 20,
  questions_count: 10,
  passing_score: 60,
})

const assessmentForm = reactive({
  id: null,
  subjectId: null,
  subjectExternalId: '',
  name: '',
  description: '',
  code: '',
  status: 'published',
  duration_minutes: 20,
  questions_count: 10,
  passing_score: 60,
  max_attempts: '',
  available_from: '',
  available_until: '',
  shuffle_questions: true,
  show_results_immediately: true,
})

const newUserForm = reactive({
  name: '',
  email: '',
  password: '',
  role: 'user',
  direction_id: '',
})

const userEditForm = reactive({
  name: '',
  direction_id: '',
})

const questionForm = reactive({
  text: '',
  max_score: 1,
  points: '',
})
const editingQuestionId = ref(null)

const aiForm = reactive({
  generationModelCode: '',
  evaluationModelCode: '',
  promptCode: 'answer_evaluation',
  promptBody: '',
})

const aiGenerationModel = computed(() => {
  const models = adminAi.value.models || []

  return models.find((model) => model.code === aiForm.generationModelCode) || models[0] || null
})

const aiEvaluationModel = computed(() => {
  const models = adminAi.value.models || []

  return models.find((model) => model.code === aiForm.evaluationModelCode) || models[0] || null
})

const questionsSubjectName = computed(() => {
  const subject = (adminSubjects.value || []).find((item) => item.external_id === questionsSubjectId.value)

  return subject?.name || 'предмет'
})

const filteredAdminUsers = computed(() => {
  const query = userSearch.value.trim().toLowerCase()

  if (!query) return adminUsers.value

  return adminUsers.value.filter((account) => {
    const haystack = `${account.name || ''} ${account.email || ''} ${account.role || ''}`.toLowerCase()

    return haystack.includes(query)
  })
})

const availableRoles = computed(() => [
  { value: 'user', label: labels.value.audience },
  { value: 'staff', label: labels.value.staffRole },
  { value: 'admin', label: 'Администратор' },
])

function roleLabel(role) {
  return availableRoles.value.find((item) => item.value === role)?.label || role
}

/*
|--------------------------------------------------------------------------
| HTTP-обёртка: сессия Laravel + CSRF
|--------------------------------------------------------------------------
*/
function readCsrfToken() {
  const cookie = document.cookie
    .split('; ')
    .find((item) => item.startsWith('XSRF-TOKEN='))

  if (!cookie) {
    throw new Error('Не найдена CSRF-cookie. Обновите страницу и попробуйте снова.')
  }

  return decodeURIComponent(cookie.substring('XSRF-TOKEN='.length))
}

/*
 * API живёт на том же компьютере, что и веб-клиент. Если страницу открыли
 * с телефона по LAN-адресу, localhost из конфигурации указывал бы на сам
 * телефон. Подставляем имя хоста страницы, сохраняя порт backend.
 */
function apiBase() {
  const configured = String(config.public.apiBase || '')

  if (typeof window === 'undefined') {
    return configured
  }

  try {
    const url = new URL(configured)
    const localHosts = ['localhost', '127.0.0.1']

    /*
     * Cookie сессии привязана к имени хоста, а не к порту. Если страницу
     * открыли по 127.0.0.1, запросы к localhost:8000 уйдут на другой хост,
     * и браузер не отдаст им CSRF-cookie. Поэтому loopback-адрес API всегда
     * выравниваем по имени хоста страницы.
     */
    if (localHosts.includes(url.hostname) && window.location.hostname) {
      url.hostname = window.location.hostname
      return url.origin
    }
  } catch {
    // Некорректный baseURL оставляем как есть: ошибку покажет $fetch.
  }

  return configured
}

async function apiRequest(path, options = {}) {
  const method = (options.method || 'GET').toUpperCase()
  const headers = {
    Accept: 'application/json',
    ...options.headers,
  }

  if (method !== 'GET') {
    await $fetch('/sanctum/csrf-cookie', {
      baseURL: apiBase(),
      credentials: 'include',
    })

    headers['X-XSRF-TOKEN'] = readCsrfToken()
  }

  return await $fetch(path, {
    baseURL: apiBase(),
    credentials: 'include',
    ...options,
    headers,
  })
}

function errorStatus(error) {
  return error?.status ?? error?.statusCode ?? error?.response?.status ?? null
}

function isForbidden(error) {
  return errorStatus(error) === 403
}

function isAuthError(error) {
  return errorStatus(error) === 401
}

function errorCode(error) {
  const data = error?.data
  return String(data?.code ?? data?.error ?? data?.reason ?? '')
}

function getErrorMessage(error) {
  const status = errorStatus(error)
  const data = error?.data

  if (data?.errors) {
    const firstError = Object.values(data.errors).flat()[0]
    if (firstError) return firstError
  }

  const serverMessage = typeof data?.message === 'string' ? data.message.trim() : ''

  if (serverMessage) return serverMessage

  if (status === 403) {
    return 'Недостаточно прав для этого действия. Обратитесь к администратору.'
  }

  if (status === 419) {
    return 'Сессия устарела. Обновите страницу и попробуйте снова.'
  }

  return error?.message || 'Произошла ошибка. Попробуйте ещё раз.'
}

function aiRequestErrorMessage(error) {
  const isNetworkError = !errorStatus(error) &&
    (error?.name === 'FetchError' || error?.name === 'TypeError')

  return isNetworkError
    ? 'Нет связи с сервером. Проверьте подключение и повторите.'
    : getErrorMessage(error)
}

/*
|--------------------------------------------------------------------------
| Загрузка данных
|--------------------------------------------------------------------------
*/
function normalizeAssessment(raw) {
  if (!raw) return null
  const id = raw.id ?? raw.external_id ?? raw.externalId ?? null
  const duration = raw.durationMinutes ?? raw.duration_minutes ?? raw.duration
  const maxAttempts = raw.maxAttempts ?? raw.max_attempts

  return {
    id,
    subjectId: raw.subjectId ?? raw.subject_id ?? raw.subject?.id ?? null,
    name: raw.name || raw.title || 'Тест',
    description: raw.description || '',
    isDefault: Boolean(raw.isDefault ?? raw.is_default),
    code: raw.code || null,
    status: raw.status || 'published',
    availableFrom: raw.availableFrom ?? raw.available_from ?? null,
    availableUntil: raw.availableUntil ?? raw.available_until ?? null,
    durationMinutes: Number(duration) || 20,
    questionsCount: Number(raw.questionsCount ?? raw.questions_count ?? 10) || 10,
    timezone: raw.timezone || 'Europe/Moscow',
    passingScore: Number(raw.passingScore ?? raw.passing_score ?? 60),
    maxAttempts: maxAttempts === null || maxAttempts === undefined || maxAttempts === ''
      ? null
      : Number(maxAttempts),
    shuffleQuestions: Boolean(raw.shuffleQuestions ?? raw.shuffle_questions ?? true),
    showResultsImmediately: Boolean(raw.showResultsImmediately ?? raw.show_results_immediately ?? true),
    questionsTotal: Number(raw.questionsTotal ?? raw.questions_total ?? raw.questionsCount ?? raw.questions_count ?? 0),
    materialsTotal: Number(raw.materialsTotal ?? raw.materials_total ?? 0),
    virtual: Boolean(raw.virtual),
  }
}

// Тесты предмета. Если backend ещё не прислал вложенный список, строим
// совместимый тест по умолчанию из legacy-полей предмета.
function subjectAssessments(subject) {
  if (!subject) return []
  const rawList = Array.isArray(subject.assessments) ? subject.assessments : []

  if (rawList.length > 0) {
    return rawList
      .map((item) => normalizeAssessment(item))
      .filter((item) => item && item.id)
      .sort((a, b) => Number(b.isDefault) - Number(a.isDefault))
  }

  const fallbackId = subject.defaultAssessmentId ?? subject.default_assessment_id
    ?? subject.assessmentId ?? subject.assessment_id ?? null

  return [normalizeAssessment({
    id: fallbackId,
    subjectId: subject.id,
    name: subject.name,
    description: subject.description,
    isDefault: true,
    status: subject.status || 'published',
    availableFrom: subject.available_from,
    availableUntil: subject.available_until,
    durationMinutes: subject.duration_minutes,
    questionsCount: subject.questions_count,
    passingScore: subject.passing_score,
    maxAttempts: subject.max_attempts,
    shuffleQuestions: subject.shuffle_questions,
    showResultsImmediately: subject.show_results_immediately,
    questionsTotal: subject.questions_total,
    virtual: !fallbackId,
  })]
}

function findAdminSubject(subjectExternalId) {
  return (adminSubjects.value || []).find((item) => item.external_id === subjectExternalId) || null
}

function defaultAssessmentFor(subject) {
  const list = subjectAssessments(subject)
  return list.find((item) => item.isDefault) || list[0] || null
}

function publishedAssessments(subject) {
  const list = subjectAssessments(subject)
  const published = list.filter((item) => item.status === 'published')
  return published.length > 0 ? published : list.filter((item) => item.status !== 'archived')
}

function chosenStudentAssessment(subject) {
  const list = publishedAssessments(subject)
  if (list.length === 0) return null
  const chosenId = assessmentChoices[subject.id]
  return list.find((item) => item.id === chosenId)
    || list.find((item) => item.isDefault)
    || list[0]
}

// Держим выбранный тест в каталоге валидным: после обновления списка
// предметов выбранный ранее тест мог быть снят с публикации или удалён.
function syncAssessmentChoices() {
  const existingIds = new Set((subjects.value || []).map((subject) => subject.id))

  Object.keys(assessmentChoices).forEach((rawId) => {
    if (!existingIds.has(Number(rawId))) delete assessmentChoices[rawId]
  })

  ;(subjects.value || []).forEach((subject) => {
    const list = publishedAssessments(subject)
    const current = assessmentChoices[subject.id]

    if (!list.some((assessment) => assessment.id === current)) {
      assessmentChoices[subject.id] = (list.find((assessment) => assessment.isDefault) || list[0])?.id || ''
    }
  })
}

function assessmentStatusLabel(status) {
  if (status === 'draft') return 'Черновик'
  if (status === 'archived') return 'Архив'
  return 'Опубликован'
}

function assessmentQuery(assessmentId) {
  return assessmentId ? `?assessment_id=${encodeURIComponent(assessmentId)}` : ''
}

const questionAssessments = computed(() => subjectAssessments(findAdminSubject(questionsSubjectId.value)))
const materialAssessments = computed(() => subjectAssessments(findAdminSubject(materialsSubjectId.value)))

const questionsAssessment = computed(() => {
  const list = questionAssessments.value
  return list.find((item) => item.id === questionsAssessmentId.value)
    || defaultAssessmentFor(findAdminSubject(questionsSubjectId.value))
})

function selectQuestionsAssessment(assessmentId) {
  questionsAssessmentId.value = assessmentId || ''
  loadQuestions(questionsSubjectId.value, { assessmentId: questionsAssessmentId.value || null })
}

function selectMaterialsAssessment(assessmentId) {
  materialsAssessmentId.value = assessmentId || ''
  loadMaterials(materialsSubjectId.value, { assessmentId: materialsAssessmentId.value || null })
}

function resetAssessmentForm() {
  assessmentForm.id = null
  assessmentForm.subjectId = null
  assessmentForm.subjectExternalId = ''
  assessmentForm.name = ''
  assessmentForm.description = ''
  assessmentForm.code = ''
  assessmentForm.status = 'published'
  assessmentForm.duration_minutes = 20
  assessmentForm.questions_count = 10
  assessmentForm.passing_score = 60
  assessmentForm.max_attempts = ''
  assessmentForm.available_from = ''
  assessmentForm.available_until = ''
  assessmentForm.shuffle_questions = true
  assessmentForm.show_results_immediately = true
  assessmentFormError.value = ''
}

function openAssessmentCreate(subject) {
  resetAssessmentForm()
  assessmentForm.subjectId = subject.id
  assessmentForm.subjectExternalId = subject.external_id
  assessmentForm.name = subject.name ? `${subject.name} — тест` : 'Новый тест'
  assessmentForm.questions_count = subject.questions_count ?? 10
  assessmentForm.duration_minutes = subject.duration_minutes ?? 20
  assessmentDialogOpen.value = true
  message.value = ''
  errorMessage.value = ''
}

function openAssessmentEdit(subject, assessment) {
  resetAssessmentForm()
  assessmentForm.id = assessment.id
  assessmentForm.subjectId = subject.id
  assessmentForm.subjectExternalId = subject.external_id
  assessmentForm.name = assessment.name
  assessmentForm.description = assessment.description || ''
  assessmentForm.code = assessment.code || ''
  assessmentForm.status = assessment.status || 'published'
  assessmentForm.duration_minutes = assessment.durationMinutes
  assessmentForm.questions_count = assessment.questionsCount
  assessmentForm.passing_score = assessment.passingScore
  assessmentForm.max_attempts = assessment.maxAttempts ?? ''
  assessmentForm.available_from = toDateTimeLocal(assessment.availableFrom)
  assessmentForm.available_until = toDateTimeLocal(assessment.availableUntil)
  assessmentForm.shuffle_questions = assessment.shuffleQuestions
  assessmentForm.show_results_immediately = assessment.showResultsImmediately
  assessmentDialogOpen.value = true
  message.value = ''
  errorMessage.value = ''
}

function closeAssessmentDialog() {
  assessmentDialogOpen.value = false
  resetAssessmentForm()
}

async function saveAssessment() {
  if (assessmentSaving.value) return

  if (!assessmentForm.subjectId) {
    assessmentFormError.value = 'Не выбран предмет.'
    return
  }

  if (!assessmentForm.name.trim()) {
    assessmentFormError.value = 'Укажите название теста.'
    return
  }

  assessmentSaving.value = true
  assessmentFormError.value = ''
  message.value = ''
  errorMessage.value = ''

  const payload = {
    name: assessmentForm.name.trim(),
    description: assessmentForm.description.trim() || null,
    code: assessmentForm.code.trim() || null,
    status: assessmentForm.status,
    duration_minutes: Number(assessmentForm.duration_minutes) || 20,
    questions_count: Math.max(1, Number(assessmentForm.questions_count) || 10),
    passing_score: Math.min(100, Math.max(0, Number(assessmentForm.passing_score) || 0)),
    max_attempts: assessmentForm.max_attempts === '' ? null : Number(assessmentForm.max_attempts),
    available_from: fromDateTimeLocal(assessmentForm.available_from),
    available_until: fromDateTimeLocal(assessmentForm.available_until),
    shuffle_questions: assessmentForm.shuffle_questions,
    show_results_immediately: assessmentForm.show_results_immediately,
  }

  try {
    if (assessmentForm.id) {
      await apiRequest(`/api/admin/assessments/${assessmentForm.id}`, {
        method: 'PATCH',
        body: payload,
      })
      message.value = 'Тест обновлён.'
    } else {
      await apiRequest(`/api/admin/subjects/${assessmentForm.subjectId}/assessments`, {
        method: 'POST',
        body: payload,
      })
      message.value = 'Тест создан.'
    }

    const subjectExternalId = assessmentForm.subjectExternalId
    assessmentDialogOpen.value = false
    resetAssessmentForm()
    await Promise.all([loadAdminSubjects({ silent: true }), loadSubjects({ silent: true })])

    if (subjectExternalId && screen.value === 'admin-questions' && questionsSubjectId.value === subjectExternalId) {
      await loadQuestions(subjectExternalId, { silent: true })
    }
  } catch (error) {
    assessmentFormError.value = getErrorMessage(error)
  } finally {
    assessmentSaving.value = false
  }
}

async function deleteAssessment(subject, assessment) {
  if (assessment.isDefault) {
    errorMessage.value = 'Тест по умолчанию удалить нельзя. Сделайте тестом по умолчанию другой тест.'
    return
  }

  if (!window.confirm(`Удалить тест «${assessment.name}»?`)) return

  try {
    await apiRequest(`/api/admin/assessments/${assessment.id}`, { method: 'DELETE' })
    message.value = 'Тест удалён.'
    errorMessage.value = ''
    await Promise.all([loadAdminSubjects({ silent: true }), loadSubjects({ silent: true })])

    if (questionsSubjectId.value === subject.external_id) {
      if (questionsAssessmentId.value === assessment.id) questionsAssessmentId.value = ''
      await loadQuestions(subject.external_id, { silent: true })
    }
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  }
}

function manageAssessment(subject, assessment) {
  screen.value = 'admin-questions'
  loadQuestions(subject.external_id, { assessmentId: assessment.id })
}

async function loadSubjects({ silent = false } = {}) {
  try {
    const result = await apiRequest('/api/subjects')
    subjects.value = result.data
    syncAssessmentChoices()
    return true
  } catch (error) {
    if (!silent) errorMessage.value = getErrorMessage(error)
    return false
  }
}

async function loadAdminSubjects({ silent = false } = {}) {
  if (!isManager.value) {
    adminSubjects.value = []
    return true
  }

  try {
    const result = await apiRequest('/api/admin/subjects')
    adminSubjects.value = result.data
    return true
  } catch (error) {
    if (!silent) errorMessage.value = getErrorMessage(error)
    return false
  }
}

// Список пользователей доступен и преподавателю (только чтение); сервер
// может ответить 403, пока роль не расширена, — это не ломает экран.
async function loadAdminUsers({ silent = false } = {}) {
  if (!isManager.value) {
    adminUsers.value = []
    userAccessDenied.value = false
    return true
  }

  try {
    const result = await apiRequest('/api/admin/users')
    adminUsers.value = result.data
    userAccessDenied.value = false
    return true
  } catch (error) {
    adminUsers.value = []

    if (isForbidden(error)) {
      userAccessDenied.value = true
      return true
    }

    if (!silent) errorMessage.value = getErrorMessage(error)
    return false
  }
}

async function loadAdminExtras({ syncForm = true, silent = false } = {}) {
  if (!isManager.value) {
    adminAi.value = { models: [], settings: [], prompts: [] }
    adminDirections.value = []
    aiError.value = ''
    return true
  }

  // Ошибка прошлой загрузки не должна висеть после успешной синхронизации.
  aiError.value = ''

  try {
    const [ai, directionsResult] = await Promise.all([
      apiRequest('/api/mobile/ai'),
      apiRequest('/api/directions'),
    ])

    adminAi.value = ai.data
    adminDirections.value = directionsResult.data

    if (syncForm) {
      syncAiModelFields(ai.data)
      const template = ai.data.prompts?.find((item) => item.code === aiForm.promptCode)
      aiForm.promptBody = template?.body || ''
    }

    return true
  } catch (error) {
    // Фоновое обновление не должно затирать экран и не спамит алертом:
    // последние успешные данные остаются, показывается тихая подсказка.
    if (!silent) errorMessage.value = getErrorMessage(error)
    return false
  }
}

function syncAiModelFields(data) {
  const generation = data.settings?.find((item) => item.purpose === 'generation')
  const evaluation = data.settings?.find((item) => item.purpose === 'evaluation')

  aiForm.generationModelCode = generation?.modelCode || ''
  aiForm.evaluationModelCode = evaluation?.modelCode || ''
}

function aiModelDescription(model) {
  if (!model) return ''

  return model.description ||
    [model.provider, model.modelKey].filter(Boolean).join(' · ') ||
    'Модель на сервере'
}

async function refreshAiModels() {
  if (aiModelsLoading.value || busy.value) return

  aiModelsLoading.value = true
  aiStatus.value = ''
  aiError.value = ''

  try {
    const ai = await apiRequest('/api/mobile/ai')
    adminAi.value = ai.data
    syncAiModelFields(ai.data)
  } catch (error) {
    aiError.value = aiRequestErrorMessage(error)
  } finally {
    aiModelsLoading.value = false
  }
}

// Публичный справочник направлений: мобильный маршрут отдаёт UUID,
// веб-маршрут — целые id. Регистрация предпочитает UUID.
async function loadDirections() {
  try {
    const result = await apiRequest('/api/mobile/directions')
    directions.value = (result.data || []).map((direction) => ({
      id: direction.id,
      name: direction.title ?? direction.name ?? 'Направление',
    }))
    directionsMode.value = 'uuid'
    return true
  } catch {
    try {
      const result = await apiRequest('/api/directions')
      directions.value = (result.data || []).map((direction) => ({
        id: direction.id,
        name: direction.name ?? direction.title ?? 'Направление',
      }))
      directionsMode.value = 'legacy'
      return true
    } catch {
      directions.value = []
      return false
    }
  }
}

async function loadQuestions(subjectId, { assessmentId = null, silent = false } = {}) {
  const subjectChanged = questionsSubjectId.value !== subjectId
  questionsSubjectId.value = subjectId
  if (!subjectId) {
    adminQuestions.value = []
    questionsAssessmentId.value = ''
    return true
  }

  const options = subjectAssessments(findAdminSubject(subjectId))
  if (assessmentId) {
    questionsAssessmentId.value = assessmentId
  } else if (subjectChanged || !options.some((item) => item.id === questionsAssessmentId.value)) {
    questionsAssessmentId.value = defaultAssessmentFor(findAdminSubject(subjectId))?.id || ''
  }

  try {
    const result = await apiRequest(
      `/api/mobile/admin/subjects/${subjectId}/questions${assessmentQuery(questionsAssessmentId.value)}`,
    )
    adminQuestions.value = result.data
    await resumeGeneration(subjectId, questionsAssessmentId.value)

    // Один предмет — один контекст, как на вкладках Android: материалы
    // переключаются вместе с вопросами.
    if (
      materialsSubjectId.value !== subjectId
      || materialsAssessmentId.value !== questionsAssessmentId.value
    ) {
      await loadMaterials(subjectId, {
        assessmentId: questionsAssessmentId.value,
        silent: true,
      })
    }

    return true
  } catch (error) {
    if (!silent) errorMessage.value = getErrorMessage(error)
    return false
  }
}

function generationStorageKey(subjectId, assessmentId = '') {
  return `aiplat.generation.${subjectId}${assessmentId ? `.${assessmentId}` : ''}`
}

function rememberGeneration(subjectId, jobId, assessmentId = '') {
  try {
    window.localStorage.setItem(generationStorageKey(subjectId, assessmentId), jobId)
  } catch {
    // localStorage может быть недоступен — не критично
  }
}

function forgetGeneration(subjectId, assessmentId = '') {
  try {
    window.localStorage.removeItem(generationStorageKey(subjectId, assessmentId))
  } catch {
    // ignore
  }
}

function storedGeneration(subjectId, assessmentId = '') {
  try {
    return window.localStorage.getItem(generationStorageKey(subjectId, assessmentId))
  } catch {
    return null
  }
}

function stopGenerationPolling() {
  if (generationTimer) {
    clearInterval(generationTimer)
    generationTimer = null
  }
}

function startGenerationPolling() {
  stopGenerationPolling()
  generationTimer = setInterval(pollGeneration, 2000)
  pollGeneration()
}

async function pollGeneration() {
  const job = generation.value

  if (!job?.jobId) {
    stopGenerationPolling()
    return
  }

  try {
    const result = await apiRequest(`/api/mobile/admin/questions/generate/${job.jobId}`)
    generation.value = { ...result.data, subjectId: job.subjectId, assessmentId: job.assessmentId }
    generationWarning.value = ''

    if (generationActive.value) {
      return
    }

    stopGenerationPolling()
    forgetGeneration(job.subjectId, job.assessmentId)

    if (result.data.status === 'done') {
      const createdCount = Number(result.data.created || 0)
      const skippedCount = Number(result.data.skipped || 0)
      const requested = Number(result.data.requested || 0)

      let note = createdCount > 0
        ? `Готово: добавлено ${createdCount} из ${requested}.`
        : (result.data.error || 'Новых вопросов не появилось.')

      if (skippedCount > 0) {
        note += ` ${skippedCount} уже были в банке.`
      }

      if (createdCount > 0 && result.data.error) {
        note += ` ${result.data.error}`
      }

      aiGenerateNote.value = note

      if (
        questionsSubjectId.value === job.subjectId
        && (!job.assessmentId || questionsAssessmentId.value === job.assessmentId)
      ) {
        await loadQuestions(job.subjectId, { silent: true })
      }

      await loadAdminSubjects({ silent: true })
    } else if (result.data.status === 'cancelled') {
      const createdCount = Number(result.data.created || 0)

      aiGenerateNote.value = `Генерация отменена. Сохранено вопросов: ${createdCount}.`

      if (
        questionsSubjectId.value === job.subjectId
        && (!job.assessmentId || questionsAssessmentId.value === job.assessmentId)
      ) {
        await loadQuestions(job.subjectId, { silent: true })
      }

      await loadAdminSubjects({ silent: true })
    } else {
      aiGenerateNote.value = result.data.error
        || 'Не удалось сгенерировать вопросы. Попробуйте ещё раз или добавьте вопрос вручную.'
    }
  } catch {
    // Сеть моргнула — задача всё равно идёт на сервере, поэтому не показываем
    // фатальную ошибку и продолжаем опрос.
    generationWarning.value = 'Связь нестабильна — продолжаем ждать ответ сервера…'
  }
}

async function startQuestionGeneration() {
  if (!questionsSubjectId.value || generationActive.value) return

  const subjectId = questionsSubjectId.value
  const assessmentId = questionsAssessmentId.value
  const count = Math.min(50, Math.max(1, Number(aiGenerateCount.value) || 3))

  aiGenerateNote.value = ''
  generationCollapsed.value = false

  try {
    const result = await apiRequest(
      `/api/mobile/admin/subjects/${subjectId}/questions/generate`,
      {
        method: 'POST',
        body: { count, ...(assessmentId ? { assessment_id: assessmentId } : {}) },
      },
    )

    generation.value = { ...result.data, subjectId, assessmentId }
    rememberGeneration(subjectId, result.data.jobId, assessmentId)
    startGenerationPolling()
  } catch (error) {
    aiGenerateNote.value = getErrorMessage(error)
  }
}

async function cancelQuestionGeneration() {
  const job = generation.value

  if (!job?.jobId || !generationActive.value) return

  try {
    await apiRequest(`/api/mobile/admin/questions/generate/${job.jobId}/cancel`, { method: 'POST' })
    await pollGeneration()
  } catch (error) {
    aiGenerateNote.value = getErrorMessage(error)
  }
}

async function resumeGeneration(subjectId, assessmentId = '') {
  const stored = storedGeneration(subjectId, assessmentId)

  if (!stored || generationActive.value) return
  if (generation.value?.jobId === stored) return

  generation.value = {
    jobId: stored,
    status: 'queued',
    requested: aiGenerateCount.value,
    created: 0,
    subjectId,
    assessmentId,
  }

  startGenerationPolling()
}

async function loadMaterials(subjectId, { assessmentId = null, silent = false } = {}) {
  const subjectChanged = materialsSubjectId.value !== subjectId
  materialsSubjectId.value = subjectId
  if (!subjectId) {
    adminMaterials.value = []
    materialsAssessmentId.value = ''
    return true
  }

  const options = subjectAssessments(findAdminSubject(subjectId))
  if (assessmentId) {
    materialsAssessmentId.value = assessmentId
  } else if (subjectChanged || !options.some((item) => item.id === materialsAssessmentId.value)) {
    materialsAssessmentId.value = defaultAssessmentFor(findAdminSubject(subjectId))?.id || ''
  }

  try {
    const result = await apiRequest(
      `/api/mobile/admin/subjects/${subjectId}/materials${assessmentQuery(materialsAssessmentId.value)}`,
    )
    adminMaterials.value = result.data
    adminMaterialsMeta.value = { chunks: Number(result.meta?.chunksCount || 0) }
    return true
  } catch (error) {
    if (!silent) errorMessage.value = getErrorMessage(error)
    return false
  }
}

/*
|--------------------------------------------------------------------------
| Экзамен / аттестация: серверная попытка с N вопросами
|--------------------------------------------------------------------------
| Контракт v2: сервер выбирает вопросы, хранит статусы, считает баллы.
| Клиент показывает вопросы, отправляет ответы/пропуски и берёт итог
| (percent/gradeCode) из ответа сервера.
*/
const EXAM_STORAGE_KEY = 'aiplat.exam.attempt'

const exam = reactive({
  visible: false,
  loading: false,
  attemptId: null,
  subjectName: '',
  assessmentId: null,
  assessmentName: '',
  status: 'in_progress',
  startedAt: null,
  expiresAt: null,
  remainingSeconds: 0,
  hasTimer: false,
  questions: [],
  position: 1,
  answeredCount: 0,
  skippedCount: 0,
  messages: [],
  earnedPoints: null,
  maxPoints: null,
  percent: null,
  gradeCode: null,
  needsReview: false,
  userName: '',
  userEmail: '',
  readOnly: false,
  submitting: false,
  completing: false,
  confirmOpen: false,
  logOpen: true,
  note: '',
  noteKind: 'info',
  drafts: {},
})

let examTickTimer = null
let examExpiresAtMs = 0
let examAutoCompleteTriggered = false
const examTyping = ref(false)

function pickNumber(...values) {
  for (const value of values) {
    if (value === null || value === undefined || value === '') continue
    const parsed = Number(value)
    if (Number.isFinite(parsed)) return parsed
  }

  return null
}

function normalizeQuestion(raw, index) {
  return {
    position: pickNumber(raw?.position, raw?.index) ?? index + 1,
    id: raw?.id ?? raw?.externalId ?? raw?.external_id ?? null,
    text: raw?.text ?? raw?.question ?? '',
    maxScore: pickNumber(raw?.maxScore, raw?.max_score) ?? 1,
    status: raw?.status || 'not_answered',
    answer: raw?.answer ?? null,
    score: pickNumber(raw?.score),
    feedback: raw?.feedback ?? null,
    needsReview: Boolean(raw?.needsReview ?? raw?.needs_review),
    points: Array.isArray(raw?.points)
      ? raw.points.map((point, pointIndex) => ({
        position: pickNumber(point?.position) ?? pointIndex + 1,
        text: point?.text ?? '',
        quote: point?.quote ?? null,
        weight: pickNumber(point?.weight) ?? 1,
      }))
      : [],
    pointResults: Array.isArray(raw?.pointResults)
      ? raw.pointResults.map((result, resultIndex) => ({
        position: pickNumber(result?.position) ?? resultIndex + 1,
        status: ['full', 'partial', 'none'].includes(result?.status) ? result.status : 'none',
        evidence: result?.evidence ?? '',
      }))
      : [],
  }
}

function normalizeMessage(raw, index) {
  return {
    id: raw?.id ?? `message-${index}`,
    role: raw?.role === 'user' ? 'user' : 'assistant',
    content: raw?.content ?? raw?.text ?? '',
    createdAt: raw?.createdAt ?? raw?.created_at ?? null,
  }
}

function normalizeAttempt(payload) {
  const data = payload?.data ?? payload ?? {}
  const questions = Array.isArray(data.questions)
    ? data.questions.map(normalizeQuestion).sort((a, b) => a.position - b.position)
    : []

  const answeredCount = pickNumber(data.answeredCount, data.answered_count)
    ?? questions.filter((question) => question.status === 'answered').length
  const skippedCount = pickNumber(data.skippedCount, data.skipped_count)
    ?? questions.filter((question) => question.status === 'skipped').length

  return {
    id: data.id ?? data.externalId ?? data.external_id ?? null,
    subjectName: data.subjectTitle ?? data.subject?.name ?? data.subject_name ?? '',
    assessmentId: data.assessmentId ?? data.assessment_id ?? null,
    assessmentName: data.assessmentTitle ?? data.assessment_title ?? '',
    status: data.status || 'in_progress',
    startedAt: data.startedAt ?? data.started_at ?? null,
    expiresAt: data.expiresAt ?? data.expires_at ?? null,
    remainingSeconds: pickNumber(data.remainingSeconds, data.remaining_seconds),
    questions,
    answeredCount,
    skippedCount,
    currentPosition: pickNumber(data.currentPosition, data.current_position),
    messages: Array.isArray(data.messages)
      ? data.messages.map(normalizeMessage)
      : [],
    earnedPoints: pickNumber(data.earnedPoints, data.earned_points),
    maxPoints: pickNumber(data.maxPoints, data.max_points),
    percent: pickNumber(data.percent),
    gradeCode: data.gradeCode ?? data.grade_code ?? null,
    needsReview: Boolean(data.needsReview ?? data.needs_review),
    userName: data.userName ?? data.user?.name ?? '',
    userEmail: data.userEmail ?? data.user?.email ?? '',
  }
}

const examQuestionCount = computed(() => exam.questions.length)
const examQuestion = computed(
  () => exam.questions.find((question) => question.position === exam.position)
    || exam.questions[0]
    || null,
)
const examUnansweredCount = computed(
  () => Math.max(0, examQuestionCount.value - exam.answeredCount - exam.skippedCount),
)
const examProgress = computed(() => {
  if (!examQuestionCount.value) return 0
  const processed = exam.answeredCount + exam.skippedCount
  return Math.min(100, Math.round((processed / examQuestionCount.value) * 100))
})
const examFinished = computed(() => exam.status !== 'in_progress')
const examCanAnswer = computed(
  () => !exam.readOnly && exam.status === 'in_progress' && Boolean(examQuestion.value),
)
const examCurrentDraft = computed(() => exam.drafts[exam.position] ?? '')
const examDraftLength = computed(() => examCurrentDraft.value.trim().length)
const examTimeWarning = computed(
  () => exam.status === 'in_progress'
    && exam.hasTimer
    && exam.remainingSeconds > 0
    && exam.remainingSeconds <= 300,
)
const examStatusText = computed(() => attemptStatusLabel(exam.status))
const examGradeText = computed(() => gradeLabel(exam.gradeCode))
const examPercentText = computed(
  () => (exam.percent === null ? '—' : `${Math.round(exam.percent)}%`),
)

function gradeLabel(code) {
  if (code === null || code === undefined || code === '') return ''
  const map = {
    5: 'отлично',
    4: 'хорошо',
    3: 'удовлетворительно',
    2: 'неудовлетворительно',
  }
  return map[String(code)] ? `${code} — ${map[String(code)]}` : String(code)
}

function formatClock(totalSeconds) {
  const seconds = Math.max(0, Math.round(Number(totalSeconds) || 0))
  const hours = Math.floor(seconds / 3600)
  const minutes = Math.floor((seconds % 3600) / 60)
  const rest = seconds % 60
  const pad = (value) => String(value).padStart(2, '0')
  return hours > 0
    ? `${hours}:${pad(minutes)}:${pad(rest)}`
    : `${pad(minutes)}:${pad(rest)}`
}

function remainingFromExpiry(value) {
  if (!value) return null
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return null
  return Math.max(0, Math.floor((date.getTime() - Date.now()) / 1000))
}

function statusLabel(status) {
  const map = {
    not_answered: 'не отвечен',
    answered: 'отвечен',
    skipped: 'пропущен',
    in_progress: 'идёт',
    graded: 'проверен',
    completed: 'завершён',
    submitted: 'отправлен',
    grading: 'на проверке',
    expired: 'истёк',
    abandoned: 'прерван',
  }
  return map[status] || status
}

function attemptStatusLabel(status) {
  return statusLabel(status)
}

function statusClass(status) {
  return `status-chip--${String(status || 'unknown').replace(/_/g, '-')}`
}

function attemptRouteId(attempt) {
  return attempt?.id ?? attempt?.external_id ?? attempt?.externalId ?? null
}

function persistExamId(id) {
  try {
    if (id === null || id === undefined) window.localStorage.removeItem(EXAM_STORAGE_KEY)
    else window.localStorage.setItem(EXAM_STORAGE_KEY, String(id))
  } catch {
    // localStorage может быть недоступен — резюме просто не сработает.
  }
}

function readPersistedExamId() {
  try {
    return window.localStorage.getItem(EXAM_STORAGE_KEY)
  } catch {
    return null
  }
}

function draftStorageKey() {
  return exam.attemptId ? `aiplat.exam.drafts.${exam.attemptId}` : null
}

function persistExamDrafts() {
  try {
    const key = draftStorageKey()

    if (key) window.localStorage.setItem(key, JSON.stringify(exam.drafts))
  } catch {
    // localStorage может быть недоступен — черновики останутся в памяти
  }
}

function restoreExamDrafts() {
  try {
    const key = draftStorageKey()
    const raw = key ? window.localStorage.getItem(key) : null

    if (!raw) return

    const saved = JSON.parse(raw)

    if (!saved || typeof saved !== 'object') return

    for (const [position, value] of Object.entries(saved)) {
      const empty = exam.drafts[position] === undefined || exam.drafts[position] === ''

      if (empty) exam.drafts[position] = value
    }
  } catch {
    // повреждённый кэш просто игнорируем
  }
}

function clearExamDrafts() {
  try {
    const key = draftStorageKey()

    if (key) window.localStorage.removeItem(key)
  } catch {
    // ignore
  }
}

function seedDraft(position) {
  if (position === null || position === undefined) return
  if (Object.prototype.hasOwnProperty.call(exam.drafts, position)) return
  const question = exam.questions.find((item) => item.position === position)
  exam.drafts[position] = question?.answer ?? ''
}

function stopExamClock() {
  if (examTickTimer !== null) {
    clearInterval(examTickTimer)
    examTickTimer = null
  }
}

function startExamClock(seconds) {
  stopExamClock()
  if (typeof window === 'undefined') return

  exam.remainingSeconds = Math.max(0, Math.round(Number(seconds) || 0))
  examExpiresAtMs = Date.now() + exam.remainingSeconds * 1000
  examAutoCompleteTriggered = false

  examTickTimer = window.setInterval(() => {
    const remaining = Math.max(
      0,
      Math.round((examExpiresAtMs - Date.now()) / 1000),
    )
    exam.remainingSeconds = remaining

    if (remaining > 0) return

    stopExamClock()
    if (examAutoCompleteTriggered || exam.readOnly || exam.status !== 'in_progress') return

    examAutoCompleteTriggered = true
    exam.note = 'Время вышло — отправляем ответы на проверку.'
    exam.noteKind = 'warning'
    completeExam({ auto: true })
  }, 1000)
}

function hydrateExam(attempt) {
  exam.visible = true
  exam.attemptId = attempt.id
  exam.subjectName = attempt.subjectName || labels.value.exam
  exam.assessmentId = attempt.assessmentId || null
  exam.assessmentName = attempt.assessmentName || ''
  exam.status = attempt.status
  exam.startedAt = attempt.startedAt
  exam.expiresAt = attempt.expiresAt
  exam.questions = attempt.questions
  exam.answeredCount = attempt.answeredCount
  exam.skippedCount = attempt.skippedCount
  exam.messages = attempt.messages
  exam.earnedPoints = attempt.earnedPoints
  exam.maxPoints = attempt.maxPoints
  exam.percent = attempt.percent
  exam.gradeCode = attempt.gradeCode
  exam.needsReview = attempt.needsReview
  exam.userName = attempt.userName
  exam.userEmail = attempt.userEmail
  exam.readOnly = !(user.value?.role === 'user' && attempt.status === 'in_progress')
  exam.confirmOpen = false
  exam.note = ''
  exam.noteKind = 'info'
  exam.drafts = {}

  const target = attempt.currentPosition
    && attempt.questions.some((question) => question.position === attempt.currentPosition)
    ? attempt.currentPosition
    : (attempt.questions.find((question) => question.status === 'not_answered')?.position
      ?? attempt.questions[0]?.position
      ?? 1)

  exam.position = target
  seedDraft(target)
  restoreExamDrafts()

  const remaining = attempt.remainingSeconds ?? remainingFromExpiry(attempt.expiresAt)
  exam.hasTimer = remaining !== null && attempt.status === 'in_progress'
  if (exam.hasTimer) startExamClock(remaining)
  else {
    stopExamClock()
    exam.remainingSeconds = remaining ?? 0
  }

  if (attempt.status === 'in_progress' && !exam.readOnly) {
    persistExamId(attempt.id)
  } else {
    persistExamId(null)
  }

  if (attempt.questions.length === 0) {
    exam.note = 'Сервер не вернул вопросы этой попытки. Проверьте данные позже или сообщите преподавателю.'
    exam.noteKind = 'warning'
  }
}

async function openAttempt(summary) {
  const id = attemptRouteId(summary)
  if (!id || exam.loading) return

  exam.loading = true
  errorMessage.value = ''

  try {
    const result = await apiRequest(`/api/attempts/${id}`)
    const attempt = normalizeAttempt(result.data)
    if (!attempt.subjectName) {
      attempt.subjectName = summary?.subject?.name ?? summary?.subjectTitle ?? ''
    }
    if (!attempt.assessmentName) {
      attempt.assessmentName = summary?.assessmentTitle ?? summary?.assessment?.name ?? ''
    }
    hydrateExam(attempt)
    await nextTick()
    document.getElementById('exam-shell')?.scrollIntoView({
      behavior: 'smooth',
      block: 'start',
    })
  } catch (error) {
    errorMessage.value = examErrorMessage(error)
  } finally {
    exam.loading = false
  }
}

async function startExam(subject, assessment = null) {
  if (busy.value) return

  const targetAssessment = assessment || chosenStudentAssessment(subject)
  const assessmentId = targetAssessment?.id ?? null
  const active = attempts.value.find(
    (attempt) => (attempt.subject_id ?? attempt.subjectId) === subject.id
      && (
        assessmentId === null
        || (attempt.assessment_id ?? attempt.assessmentId ?? null) === assessmentId
      )
      && attempt.status === 'in_progress',
  )

  if (active) {
    await openAttempt(active)
    return
  }

  busy.value = true
  message.value = ''
  errorMessage.value = ''
  exam.note = ''

  try {
    const result = await apiRequest(`/api/subjects/${subject.id}/attempts`, {
      method: 'POST',
      body: assessmentId ? { assessment_id: assessmentId } : {},
    })
    const attempt = normalizeAttempt(result.data)
    if (!attempt.subjectName) attempt.subjectName = subject.name
    if (!attempt.assessmentName) attempt.assessmentName = targetAssessment?.name || ''
    if (!attempt.assessmentId) attempt.assessmentId = assessmentId
    hydrateExam(attempt)

    // §4.1 не обязан содержать remainingSeconds/messages: если таймера нет,
    // перечитываем попытку по §4.3, чтобы отсчёт и журнал были доступны сразу.
    if (!exam.hasTimer) await refreshExamState()

    message.value = exam.questions.length
      ? `${labels.value.exam} начата.`
      : `${labels.value.exam} открыта, но вопросы пока не получены.`
    await loadAttempts({ silent: true })
    await nextTick()
    document.getElementById('exam-shell')?.scrollIntoView({
      behavior: 'smooth',
      block: 'start',
    })
  } catch (error) {
    errorMessage.value = examErrorMessage(error)
  } finally {
    busy.value = false
  }
}

async function restoreExam() {
  if (user.value?.role !== 'user') return
  const savedId = readPersistedExamId()
  if (!savedId) return

  try {
    const result = await apiRequest(`/api/attempts/${savedId}`)
    const attempt = normalizeAttempt(result.data)

    if (attempt.status === 'in_progress') {
      hydrateExam(attempt)
      message.value = `${labels.value.exam} восстановлена с сохранённым прогрессом.`
    } else {
      persistExamId(null)
    }
  } catch {
    persistExamId(null)
  }
}

function closeExam() {
  exam.visible = false
  exam.confirmOpen = false
  // Отсчёт останавливаем: при возврате остаток времени перечитаем с сервера.
  stopExamClock()
  stopDictation()
  stopSpeaking()
}

function goToQuestion(position) {
  if (!exam.questions.some((question) => question.position === position)) return
  exam.position = position
  seedDraft(position)
  exam.note = ''
  exam.noteKind = 'info'
  stopSpeaking()
  stopDictation()
  examTyping.value = false
}

function onDraftInput(event) {
  exam.drafts[exam.position] = event.target.value
  examTyping.value = true
  persistExamDrafts()
}

function applyQuestionUpdate(payload, position) {
  const data = payload?.data ?? payload ?? {}
  const updated = data.question ?? (data.position != null && data.status != null ? data : null)
  const index = exam.questions.findIndex((question) => question.position === position)

  if (updated && index >= 0) {
    const merged = normalizeQuestion({ ...exam.questions[index], ...updated }, index)
    merged.position = position
    exam.questions.splice(index, 1, merged)
    exam.drafts[position] = merged.answer ?? exam.drafts[position] ?? ''
  }

  exam.answeredCount = pickNumber(data.answeredCount, data.answered_count)
    ?? exam.questions.filter((question) => question.status === 'answered').length
  exam.skippedCount = pickNumber(data.skippedCount, data.skipped_count)
    ?? exam.questions.filter((question) => question.status === 'skipped').length

  const currentPosition = pickNumber(data.currentPosition, data.current_position)
  if (currentPosition && exam.questions.some((item) => item.position === currentPosition)) {
    exam.position = currentPosition
    seedDraft(currentPosition)
  }
}

function goToNextUnprocessed() {
  const next = exam.questions.find(
    (question) => question.position > exam.position
      && question.status === 'not_answered',
  ) ?? exam.questions.find((question) => question.position > exam.position)

  if (next) {
    goToQuestion(next.position)
  } else if (examUnansweredCount.value === 0) {
    exam.note = `Все вопросы обработаны. Можно завершать ${labels.value.examAccusative}.`
    exam.noteKind = 'success'
  }
}

async function patchQuestion(body, { advance = true } = {}) {
  const question = examQuestion.value
  if (!question || exam.submitting) return

  exam.submitting = true
  exam.note = ''
  exam.noteKind = 'info'
  errorMessage.value = ''
  const position = question.position

  try {
    const result = await apiRequest(
      `/api/attempts/${exam.attemptId}/questions/${position}`,
      { method: 'PATCH', body },
    )

    const beforePosition = exam.position
    applyQuestionUpdate(result, position)
    examTyping.value = false

    // Если сервер сам предложил следующий вопрос (currentPosition),
    // его выбор приоритетнее локального «вперёд».
    if (advance && exam.position === beforePosition) goToNextUnprocessed()
    else seedDraft(exam.position)
  } catch (error) {
    const noteText = examErrorMessage(error)
    if (errorStatus(error) === 422) {
      // 422 может значить, что попытка уже завершена на сервере.
      await refreshExamState()
    }
    exam.note = noteText
    exam.noteKind = 'error'
  } finally {
    exam.submitting = false
  }
}

async function submitAnswer() {
  if (!examCanAnswer.value) return

  if (!examCurrentDraft.value.trim()) {
    exam.note = 'Введите ответ или воспользуйтесь диктовкой.'
    exam.noteKind = 'warning'
    return
  }

  await patchQuestion({ answer: examCurrentDraft.value.trim() })
}

async function skipQuestion() {
  if (!examCanAnswer.value) return

  // Не теряем набранный текст: сначала его нужно отправить или очистить поле.
  if (examCurrentDraft.value.trim()) {
    exam.note = 'В поле есть ответ. Отправьте его кнопкой «Ответить» или очистите поле, чтобы пропустить вопрос.'
    exam.noteKind = 'warning'
    return
  }

  await patchQuestion({ skip: true })
}

async function refreshExamState() {
  if (!exam.attemptId) return

  try {
    const result = await apiRequest(`/api/attempts/${exam.attemptId}`)
    const attempt = normalizeAttempt(result.data)
    const wasReadOnly = exam.readOnly
    const subjectName = exam.subjectName
    hydrateExam(attempt)
    exam.subjectName = attempt.subjectName || subjectName
    if (wasReadOnly) exam.readOnly = !(user.value?.role === 'user' && attempt.status === 'in_progress')
  } catch {
    // Тихий фолбэк: экран сохраняет последние данные.
  }
}

// Android досылает черновики перед завершением; веб раньше терял набранный,
// но не отправленный текст. Отправляем всё, что отличается от серверного ответа.
async function submitPendingDrafts() {
  if (!exam.attemptId || !examCanAnswer.value) return 0

  const pending = exam.questions.filter((question) => {
    const draft = exam.drafts[question.position]
    if (typeof draft !== 'string' || !draft.trim()) return false
    return draft.trim() !== String(question.answer ?? '').trim()
  })
  let failed = 0

  for (const question of pending) {
    try {
      const result = await apiRequest(
        `/api/attempts/${exam.attemptId}/questions/${question.position}`,
        { method: 'PATCH', body: { answer: exam.drafts[question.position].trim() } },
      )
      applyQuestionUpdate(result, question.position)
    } catch {
      failed += 1
    }
  }

  return failed
}

async function completeExam({ auto = false } = {}) {
  if (!exam.attemptId || exam.completing) return

  exam.confirmOpen = false
  exam.completing = true
  exam.note = ''
  exam.noteKind = 'info'
  let draftFailures = 0

  try {
    draftFailures = await submitPendingDrafts()
    if (draftFailures > 0) {
      // Не завершаем попытку: иначе сервер посчитает результат без части
      // ответов, а `clearExamDrafts` уничтожит единственную копию текста.
      persistExamDrafts()
      exam.note = `Не удалось отправить черновики ответов: ${draftFailures}. Попытка не завершена — проверьте соединение и повторите.`
      exam.noteKind = 'error'
      return
    }

    const result = await apiRequest(`/api/attempts/${exam.attemptId}/complete`, {
      method: 'POST',
    })
    const completed = normalizeAttempt(result.data)

    exam.status = completed.status
    if (completed.questions.length > 0) exam.questions = completed.questions
    if (completed.messages.length > 0) exam.messages = completed.messages
    exam.answeredCount = completed.answeredCount
    exam.skippedCount = completed.skippedCount
    exam.earnedPoints = completed.earnedPoints
    exam.maxPoints = completed.maxPoints
    exam.percent = completed.percent
    exam.gradeCode = completed.gradeCode
    exam.needsReview = completed.needsReview
    exam.readOnly = true
    exam.remainingSeconds = 0
    exam.hasTimer = false
    stopExamClock()
    stopDictation()
    stopSpeaking()
    persistExamId(null)
    clearExamDrafts()

    exam.note = auto
      ? 'Время вышло: ответы отправлены, сервер рассчитал результат.'
      : `${labels.value.exam} завершена. Результат рассчитан сервером.`
    exam.noteKind = auto ? 'warning' : 'success'

    await loadAttempts({ silent: true })
    if (isManager.value) await loadStats()
  } catch (error) {
    persistExamDrafts()
    if (errorStatus(error) === 422) {
      await refreshExamState()
      exam.note = examErrorMessage(error)
      exam.noteKind = 'error'
    } else {
      exam.note = examErrorMessage(error)
      exam.noteKind = 'error'
    }
  } finally {
    exam.completing = false
  }
}

function examErrorMessage(error) {
  const code = errorCode(error)
  const messages = {
    window_closed: `Окно доступа к этому ${labels.value.examDative} закрыто. Обратитесь к преподавателю.`,
    no_questions: `В этой ${labels.value.subject.toLowerCase()} пока нет вопросов — попытка невозможна. Сообщите преподавателю.`,
    attempts_exhausted: 'Лимит попыток исчерпан. Следующая попытка будет доступна после решения преподавателя.',
    ai_unavailable: 'Сервис ИИ временно недоступен. Попробуйте начать через минуту.',
    already_completed: 'Попытка уже завершена. Показан сохранённый результат.',
    attempt_expired: 'Время на попытку истекло. Ответы больше не принимаются.',
    attempt_not_found: 'Попытка не найдена. Обновите список попыток.',
    not_owner: 'Отвечать можно только на свою попытку.',
    unauthorized: 'Сессия истекла. Войдите снова, чтобы продолжить.',
  }

  if (messages[code]) return messages[code]
  if (errorStatus(error) === 503) return messages.ai_unavailable
  if (errorStatus(error) === 404) return messages.attempt_not_found

  return getErrorMessage(error)
}

function onDraftKeydown(event) {
  if (event.key === 'Enter' && (event.ctrlKey || event.metaKey) && examCanAnswer.value) {
    event.preventDefault()
    submitAnswer()
  }
}

// Применяет ответ списка попыток: данные + мета постраничной навигации.
function applyAttemptsPayload(payload) {
  const items = Array.isArray(payload?.data) ? payload.data : []
  attempts.value = items
  attemptsMeta.total = pickNumber(payload?.meta?.total) ?? items.length
  attemptsMeta.currentPage = pickNumber(payload?.meta?.currentPage) ?? 1
  attemptsMeta.lastPage = pickNumber(payload?.meta?.lastPage) ?? 1
}

async function loadAttempts({ silent = false } = {}) {
  if (!user.value) return true

  attemptsLoading.value = true

  try {
    applyAttemptsPayload(await apiRequest(`/api/attempts${attemptQueryString()}`))
    attemptsError.value = ''
    return true
  } catch (error) {
    attemptsError.value = getErrorMessage(error)
    if (!silent) errorMessage.value = attemptsError.value
    return false
  } finally {
    attemptsLoading.value = false
  }
}

/*
|--------------------------------------------------------------------------
| Фильтры попыток
|--------------------------------------------------------------------------
*/
function attemptQueryString() {
  const params = new URLSearchParams()

  if (attemptFilters.subject_id) params.set('subject_id', attemptFilters.subject_id)
  if (attemptFilters.status) params.set('status', attemptFilters.status)
  if (isManager.value && attemptFilters.user_id) {
    params.set('user_id', attemptFilters.user_id)
  }
  if (attemptFilters.from) params.set('from', `${attemptFilters.from}T00:00:00`)
  if (attemptFilters.to) params.set('to', `${attemptFilters.to}T23:59:59`)

  if (attemptsMeta.currentPage > 1) {
    params.set('page', String(attemptsMeta.currentPage))
  }

  const query = params.toString()
  return query ? `?${query}` : ''
}

function goAttemptsPage(page) {
  const target = Math.min(Math.max(1, Number(page) || 1), attemptsMeta.lastPage || 1)

  if (target === attemptsMeta.currentPage) return

  attemptsMeta.currentPage = target
  loadAttempts()
}

function resetAttemptFilters() {
  attemptsMeta.currentPage = 1
  attemptFilters.subject_id = ''
  attemptFilters.status = ''
  attemptFilters.user_id = ''
  attemptFilters.from = ''
  attemptFilters.to = ''
  loadAttempts()
}

/*
|--------------------------------------------------------------------------
| Статистика (admin / teacher)
|--------------------------------------------------------------------------
*/
const stats = reactive({
  loading: false,
  ready: false,
  error: '',
  data: {
    totals: {
      attempts: 0,
      students: 0,
      averagePercent: null,
      needsReview: 0,
      gradeDistribution: { 5: 0, 4: 0, 3: 0, 2: 0 },
    },
    subjects: [],
    students: [],
  },
})

const statsFilters = reactive({
  subject_id: '',
  direction_id: '',
  from: '',
  to: '',
})

function numberOrZero(value) {
  return pickNumber(value) ?? 0
}

function normalizeStats(payload) {
  const data = payload?.data ?? payload ?? {}
  const totals = data.totals ?? {}
  const distribution = totals.gradeDistribution ?? totals.grade_distribution ?? {}

  return {
    totals: {
      attempts: numberOrZero(totals.attempts),
      students: numberOrZero(totals.students),
      averagePercent: pickNumber(totals.averagePercent, totals.average_percent),
      needsReview: numberOrZero(totals.needsReview, totals.needs_review),
      gradeDistribution: {
        5: numberOrZero(distribution['5']),
        4: numberOrZero(distribution['4']),
        3: numberOrZero(distribution['3']),
        2: numberOrZero(distribution['2']),
      },
    },
    subjects: (data.subjects || []).map((subject) => ({
      id: subject.id ?? subject.subjectId ?? subject.subject_id ?? null,
      title: subject.title ?? subject.name ?? '—',
      attempts: numberOrZero(subject.attempts),
      averagePercent: pickNumber(subject.averagePercent, subject.average_percent),
      students: numberOrZero(subject.students ?? subject.studentsCount),
    })),
    directions: (data.directions || []).map((direction) => ({
      id: direction.id ?? null,
      title: direction.title ?? direction.name ?? '—',
      attempts: numberOrZero(direction.attempts),
      students: numberOrZero(direction.students),
      averagePercent: pickNumber(direction.averagePercent, direction.average_percent),
    })),
    students: (data.students || []).map((student) => ({
      id: student.id ?? student.userId ?? student.user_id ?? null,
      fullName: student.fullName ?? student.full_name ?? student.name ?? '—',
      attempts: numberOrZero(student.attempts),
      averagePercent: pickNumber(student.averagePercent, student.average_percent),
      bestPercent: pickNumber(student.bestPercent, student.best_percent),
      lastAttemptAt: student.lastAttemptAt ?? student.last_attempt_at ?? null,
    })),
  }
}

const statsGradeRows = computed(() => {
  const distribution = stats.data.totals.gradeDistribution
  const max = Math.max(1, ...[2, 3, 4, 5].map((grade) => distribution[grade] || 0))
  return [5, 4, 3, 2].map((grade) => ({
    grade,
    label: gradeLabel(grade) || String(grade),
    count: distribution[grade] || 0,
    width: Math.round(((distribution[grade] || 0) / max) * 100),
  }))
})

function statsQueryString() {
  const params = new URLSearchParams()

  if (statsFilters.subject_id) params.set('subject_id', statsFilters.subject_id)
  if (statsFilters.direction_id) params.set('direction_id', statsFilters.direction_id)
  if (statsFilters.from) params.set('from', `${statsFilters.from}T00:00:00`)
  if (statsFilters.to) params.set('to', `${statsFilters.to}T23:59:59`)

  const query = params.toString()
  return query ? `?${query}` : ''
}

async function loadStats({ manual = false } = {}) {
  if (!isManager.value) return true
  // Фоновая синхронизация не должна дёргать кнопку и скелетон каждые 25 с.
  if (manual || !stats.ready) stats.loading = true

  try {
    const result = await apiRequest(`/api/admin/stats${statsQueryString()}`)
    stats.data = normalizeStats(result.data)
    stats.error = ''
    stats.ready = true
    return true
  } catch (error) {
    const status = errorStatus(error)

    if (status === 403) {
      stats.error = 'Статистика доступна администратору и преподавателю.'
    } else if (status === 404 || status === 405) {
      stats.error = 'Сервер пока не отдаёт статистику: раздел включится после обновления backend.'
    } else {
      stats.error = `Не удалось загрузить статистику: ${getErrorMessage(error)}`
    }

    return false
  } finally {
    stats.loading = false
  }
}

function resetStatsFilters() {
  statsFilters.subject_id = ''
  statsFilters.direction_id = ''
  statsFilters.from = ''
  statsFilters.to = ''
  loadStats({ manual: true })
}

/*
|--------------------------------------------------------------------------
| Каталог, админка: предметы, пользователи, банк, ИИ
|--------------------------------------------------------------------------
*/
const availableDirectionsForAdmin = computed(() => adminDirections.value)
const filterSubjects = computed(
  () => (isManager.value ? adminSubjects.value : subjects.value),
)
const filterStudents = computed(
  () => (isManager.value ? adminUsers.value : []),
)

function activeAttemptFor(subjectId, assessmentId = null) {
  return attempts.value.find(
    (attempt) => (attempt.subject_id ?? attempt.subjectId) === subjectId
      && (
        assessmentId === null
        || (attempt.assessment_id ?? attempt.assessmentId ?? null) === assessmentId
      )
      && attempt.status === 'in_progress',
  ) || null
}

function toDateTimeLocal(value) {
  if (!value) return ''
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return ''

  const pad = (number) => String(number).padStart(2, '0')
  return [
    date.getFullYear(),
    pad(date.getMonth() + 1),
    pad(date.getDate()),
  ].join('-') + `T${pad(date.getHours())}:${pad(date.getMinutes())}`
}

function fromDateTimeLocal(value) {
  if (!value) return null
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? null : date.toISOString()
}

function parsePointsInput(raw) {
  return String(raw || '')
    .split('\n')
    .map((line) => line.trim())
    .filter(Boolean)
    .map((line) => {
      const [text, quote, weight] = line.split('|').map((part) => part.trim())
      const parsedWeight = Number(weight)

      return {
        text: text || '',
        quote: quote || null,
        weight: Number.isFinite(parsedWeight) && parsedWeight > 0 ? parsedWeight : 1,
      }
    })
    .filter((point) => point.text !== '')
}

function resetQuestionForm() {
  editingQuestionId.value = null
  questionForm.text = ''
  questionForm.points = ''
  questionForm.max_score = 1
}

function startQuestionEdit(question) {
  editingQuestionId.value = question.id
  questionForm.text = question.text || ''
  questionForm.max_score = Number(question.maxScore ?? question.max_score ?? 1)
  questionForm.points = (question.points || [])
    .map((point) => {
      const weight = Number(point.weight ?? 1)
      const suffix = weight !== 1 ? ` | ${weight}` : ''

      return `${point.text} | ${point.quote || ''}${suffix}`
    })
    .join('\n')

  if (typeof window !== 'undefined') {
    window.scrollTo({ top: 0, behavior: 'smooth' })
  }
}

async function submitQuestionForm() {
  if (!questionsSubjectId.value || !questionForm.text.trim() || busy.value) return

  busy.value = true
  errorMessage.value = ''
  message.value = ''

  try {
    const payload = {
      text: questionForm.text.trim(),
      max_score: Number(questionForm.max_score) || 1,
      points: parsePointsInput(questionForm.points),
      ...(questionsAssessmentId.value ? { assessment_id: questionsAssessmentId.value } : {}),
    }

    if (editingQuestionId.value) {
      await apiRequest(
        `/api/mobile/admin/subjects/${questionsSubjectId.value}/questions/${editingQuestionId.value}`,
        { method: 'PATCH', body: payload },
      )
      message.value = 'Вопрос обновлён. Изменения уже видны в Android-приложении.'
    } else {
      await apiRequest(`/api/mobile/admin/subjects/${questionsSubjectId.value}/questions`, {
        method: 'POST',
        body: payload,
      })
      message.value = 'Вопрос добавлен в общий банк.'
    }

    resetQuestionForm()
    await loadQuestions(questionsSubjectId.value)
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    busy.value = false
  }
}

async function deleteQuestion(question) {
  if (!questionsSubjectId.value || busy.value) return

  busy.value = true
  errorMessage.value = ''

  try {
    await apiRequest(
      `/api/mobile/admin/subjects/${questionsSubjectId.value}/questions/${question.id}`,
      { method: 'DELETE' },
    )
    await loadQuestions(questionsSubjectId.value)
    message.value = 'Вопрос удалён.'
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    busy.value = false
  }
}

async function downloadMaterial(material) {
  try {
    const path = new URL(material.downloadUrl, apiBase()).pathname
    const blob = await $fetch(path, {
      baseURL: apiBase(),
      credentials: 'include',
      responseType: 'blob',
    })

    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = material.originalName
    link.click()
    URL.revokeObjectURL(url)
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  }
}

function selectBankMaterial(event) {
  bankMaterialFiles[materialsSubjectId.value] = event.target.files?.[0] || null
}

// Загрузка в общий банк материалов — та же таблица `materials`,
// которую читает и пишет Android-приложение.
async function uploadBankMaterial() {
  const subjectId = materialsSubjectId.value
  const file = bankMaterialFiles[subjectId]

  if (!file || busy.value) {
    if (!file) errorMessage.value = 'Выберите файл учебного материала.'
    return
  }

  busy.value = true
  message.value = ''
  errorMessage.value = ''

  try {
    const formData = new FormData()
    formData.append('file', file)
    if (materialsAssessmentId.value) {
      formData.append('assessment_id', materialsAssessmentId.value)
    }

    const result = await apiRequest(
      `/api/mobile/admin/subjects/${subjectId}/materials`,
      { method: 'POST', body: formData },
    )

    bankMaterialFiles[subjectId] = null
    bankMaterialInputKeys[subjectId] = (bankMaterialInputKeys[subjectId] || 0) + 1
    await loadMaterials(subjectId)

    const status = result.data?.status
    message.value = status === 'ready'
      ? 'Материал загружен и обработан. Он доступен в Android-приложении.'
      : 'Материал загружен в общий банк. Он доступен в Android-приложении.'
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    busy.value = false
  }
}

async function deleteMaterial(material) {
  if (busy.value) return

  const confirmed = window.confirm(
    `Удалить материал «${material.originalName}» из общего банка?`,
  )
  if (!confirmed) return

  busy.value = true
  message.value = ''
  errorMessage.value = ''

  try {
    await apiRequest(
      `/api/mobile/admin/materials/${material.id}${assessmentQuery(materialsAssessmentId.value)}`,
      {
      method: 'DELETE',
      },
    )
    await loadMaterials(materialsSubjectId.value)
    message.value = 'Материал удалён из общего банка.'
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    busy.value = false
  }
}

async function addUser() {
  if (busy.value || !newUserForm.email.trim()) return

  busy.value = true
  errorMessage.value = ''
  message.value = ''

  try {
    await apiRequest('/api/admin/users', {
      method: 'POST',
      body: {
        name: newUserForm.name.trim(),
        email: newUserForm.email.trim(),
        password: newUserForm.password,
        role: newUserForm.role,
        direction_id: newUserForm.direction_id
          ? Number(newUserForm.direction_id)
          : null,
      },
    })

    newUserForm.name = ''
    newUserForm.email = ''
    newUserForm.password = ''
    newUserForm.role = 'user'
    newUserForm.direction_id = ''
    await Promise.all([loadAdminUsers(), loadStats()])
    userDialogOpen.value = false
    message.value = 'Пользователь создан и виден в Android-приложении.'
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    busy.value = false
  }
}

async function deleteUser(account) {
  if (busy.value) return

  const confirmed = window.confirm(
    `Удалить пользователя ${account.email}? Он потеряет доступ.`,
  )
  if (!confirmed) return

  busy.value = true
  errorMessage.value = ''

  try {
    await apiRequest(`/api/admin/users/${account.id}`, { method: 'DELETE' })
    await Promise.all([loadAdminUsers(), loadStats()])
    message.value = 'Пользователь удалён.'
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    busy.value = false
  }
}

function startUserEdit(account) {
  editingUserId.value = account.id
  userEditForm.name = account.name || ''
  userEditForm.direction_id = account.direction?.id ?? account.direction_id ?? ''
  message.value = ''
  errorMessage.value = ''
}

function cancelUserEdit() {
  editingUserId.value = null
  userEditForm.name = ''
  userEditForm.direction_id = ''
}

// Контракт v2: PATCH /api/admin/users/{user} — ФИО и направление.
// Сервер принимает `name` и `direction_id` (целый id или UUID направления).
async function saveUserEdit(account) {
  if (busy.value) return
  if (!userEditForm.name.trim()) {
    errorMessage.value = 'Укажите ФИО.'
    return
  }

  busy.value = true
  errorMessage.value = ''
  message.value = ''

  try {
    await apiRequest(`/api/admin/users/${account.id ?? account.external_id}`, {
      method: 'PATCH',
      body: {
        name: userEditForm.name.trim(),
        direction_id: userEditForm.direction_id || null,
      },
    })

    await Promise.all([loadAdminUsers(), loadStats()])
    cancelUserEdit()
    message.value = 'Данные пользователя обновлены.'
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    busy.value = false
  }
}

async function saveAiModel(purpose, event) {
  if (busy.value || aiModelsLoading.value) return

  const code = event.target.value
  const previousCode = purpose === 'generation'
    ? (aiForm.generationModelCode || aiGenerationModel.value?.code || '')
    : (aiForm.evaluationModelCode || aiEvaluationModel.value?.code || '')

  if (!code) {
    event.target.value = previousCode
    aiError.value = 'Выберите модель из списка.'
    return
  }

  busy.value = true
  aiStatus.value = ''
  aiError.value = ''

  try {
    await apiRequest('/api/mobile/ai/settings', {
      method: 'PATCH',
      body: { purpose, model_code: code },
    })

    const ai = await apiRequest('/api/mobile/ai')
    adminAi.value = ai.data
    syncAiModelFields(ai.data)

    aiStatus.value = purpose === 'generation'
      ? 'Модель генерации сохранена на сервере'
      : 'Модель проверки сохранена на сервере'
  } catch (error) {
    aiError.value = aiRequestErrorMessage(error)
    // Смена модели авторитетна только на сервере: возвращаем прежний выбор.
    event.target.value = previousCode
  } finally {
    busy.value = false
  }
}

function selectPrompt(code) {
  aiStatus.value = ''
  aiError.value = ''
  aiForm.promptCode = code
  const template = adminAi.value.prompts?.find((item) => item.code === code)
  aiForm.promptBody = template?.body || ''
}

async function savePrompt() {
  if (busy.value || aiModelsLoading.value || !aiForm.promptBody.trim()) return

  busy.value = true
  aiStatus.value = ''
  aiError.value = ''

  try {
    await apiRequest(`/api/mobile/ai/prompts/${aiForm.promptCode}`, {
      method: 'PUT',
      body: { body: aiForm.promptBody },
    })

    if (!(await loadAdminExtras({ silent: true }))) {
      aiError.value = 'Промпт сохранён, но обновить данные не удалось.'
      return
    }

    aiStatus.value = 'Сохранена новая версия промпта.'
  } catch (error) {
    aiError.value = aiRequestErrorMessage(error)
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
  subjectForm.status = 'published'
  subjectForm.available_from = ''
  subjectForm.available_until = ''
  subjectForm.duration_minutes = 20
  subjectForm.questions_count = 10
  subjectForm.passing_score = 60
}

function openSubjectCreate() {
  resetSubjectForm()
  subjectDialogOpen.value = true
}

function closeSubjectDialog() {
  subjectDialogOpen.value = false
  resetSubjectForm()
}

function editSubject(subject) {
  editingSubjectId.value = subject.id
  subjectForm.name = subject.name
  subjectForm.description = subject.description || ''
  subjectForm.is_active = subject.is_active
  subjectForm.max_attempts = subject.max_attempts ?? ''
  subjectForm.status = subject.status || 'published'
  subjectForm.available_from = toDateTimeLocal(subject.available_from)
  subjectForm.available_until = toDateTimeLocal(subject.available_until)
  subjectForm.duration_minutes = subject.duration_minutes ?? 20
  subjectForm.questions_count = subject.questions_count ?? 10
  subjectForm.passing_score = subject.passing_score ?? 60
  subjectDialogOpen.value = true
  message.value = ''
  errorMessage.value = ''
}

async function saveSubject() {
  if (busy.value) return

  if (!editingSubjectId.value && !isAdmin.value) {
    errorMessage.value = 'Создавать предметы может только администратор.'
    return
  }

  busy.value = true
  message.value = ''
  errorMessage.value = ''

  const payload = {
    name: subjectForm.name.trim(),
    description: subjectForm.description.trim() || null,
    is_active: subjectForm.is_active,
    max_attempts:
      subjectForm.max_attempts === '' ? null : Number(subjectForm.max_attempts),
    status: subjectForm.status,
    available_from: fromDateTimeLocal(subjectForm.available_from),
    available_until: fromDateTimeLocal(subjectForm.available_until),
    duration_minutes: Number(subjectForm.duration_minutes) || 20,
    questions_count: Number(subjectForm.questions_count) || 10,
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

    subjectDialogOpen.value = false
    resetSubjectForm()
    await Promise.all([loadAdminSubjects(), loadSubjects(), loadStats()])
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
      { method: 'POST', body: formData },
    )

    materialFiles[subject.id] = null
    materialInputKeys[subject.id] = (materialInputKeys[subject.id] || 0) + 1
    await loadAdminSubjects()

    const chunkCount = result.data.chunks_count ?? 0
    message.value = `Материал загружен и обработан. Подготовлено фрагментов: ${chunkCount}.`
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    busy.value = false
  }
}

async function deleteSubjectMaterial(subject) {
  if (busy.value || !subject.material_original_name) return

  busy.value = true
  message.value = ''
  errorMessage.value = ''

  try {
    await apiRequest(`/api/admin/subjects/${subject.id}/material`, { method: 'DELETE' })
    await loadAdminSubjects()
    message.value = 'Вложение предмета удалено.'
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    busy.value = false
  }
}

async function deleteSubject(subject) {
  if (busy.value || !isAdmin.value) return

  const confirmed = window.confirm(
    `Удалить предмет «${subject.name}»? Это действие нельзя отменить.`,
  )
  if (!confirmed) return

  busy.value = true
  message.value = ''
  errorMessage.value = ''

  try {
    await apiRequest(`/api/admin/subjects/${subject.id}`, { method: 'DELETE' })
    await Promise.all([loadAdminSubjects(), loadSubjects(), loadStats()])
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

/*
|--------------------------------------------------------------------------
| Вход, регистрация, выход
|--------------------------------------------------------------------------
*/
async function login() {
  busy.value = true
  message.value = ''
  errorMessage.value = ''

  loginForm.email = loginForm.email.trim().toLowerCase()

  try {
    const result = await apiRequest('/api/login', {
      method: 'POST',
      body: loginForm,
    })

    user.value = result.data
    await loadWorkspace()
    await restoreExam()
    startAutoRefresh()
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    busy.value = false
  }
}

async function sendRegistrationCode(resend = false) {
  if (!resend && !registrationForm.consent) {
    errorMessage.value = 'Подтвердите согласие на обработку персональных данных.'
    return
  }

  busy.value = true
  message.value = ''
  errorMessage.value = ''

  registrationForm.email = registrationForm.email.trim().toLowerCase()

  try {
    const result = await apiRequest('/api/register/request-code', {
      method: 'POST',
      body: { email: registrationForm.email },
    })

    codeRequested.value = true
    registrationDebugCode.value = result.debugCode || ''
    message.value = result.message
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    busy.value = false
  }
}

function requestRegistrationCode() {
  return sendRegistrationCode(false)
}

function resendRegistrationCode() {
  return sendRegistrationCode(true)
}

async function verifyRegistration() {
  busy.value = true
  message.value = ''
  errorMessage.value = ''

  registrationForm.email = registrationForm.email.trim().toLowerCase()

  try {
    const payload = {
      name: registrationForm.name,
      email: registrationForm.email,
      code: registrationForm.code,
      password: registrationForm.password,
      password_confirmation: registrationForm.password_confirmation,
    }

    if (registrationForm.direction_id) {
      payload.direction_id = directionsMode.value === 'legacy'
        ? Number(registrationForm.direction_id)
        : registrationForm.direction_id
    }

    const result = await apiRequest('/api/register/verify', {
      method: 'POST',
      body: payload,
    })

    user.value = result.data
    await loadWorkspace()
    startAutoRefresh()
    message.value = result.message
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    busy.value = false
  }
}

function normalizeRegistrationCode() {
  registrationForm.code = registrationForm.code.replace(/\D/g, '').slice(0, 6)
}

function editRegistrationData() {
  codeRequested.value = false
  registrationForm.code = ''
  registrationDebugCode.value = ''
  registrationPasswordVisible.value = false
  message.value = ''
  errorMessage.value = ''
}

async function logout() {
  busy.value = true
  errorMessage.value = ''

  try {
    await apiRequest('/api/logout', { method: 'POST' })

    stopAutoRefresh()
    stopExamClock()
    stopDictation()
    stopSpeaking()
    persistExamId(null)

    user.value = null
    subjects.value = []
    attempts.value = []
    adminSubjects.value = []
    adminUsers.value = []
    adminQuestions.value = []
    adminMaterials.value = []
    adminAi.value = { models: [], settings: [], prompts: [] }
    adminDirections.value = []
    aiForm.generationModelCode = ''
    aiForm.evaluationModelCode = ''
    aiForm.promptCode = 'answer_evaluation'
    aiForm.promptBody = ''
    aiStatus.value = ''
    aiError.value = ''
    mode.value = 'login'
    codeRequested.value = false
    registrationDebugCode.value = ''
    loginForm.password = ''
    registrationForm.consent = false
    registrationForm.name = ''
    registrationForm.email = ''
    registrationForm.code = ''
    registrationForm.password = ''
    registrationForm.password_confirmation = ''
    registrationForm.direction_id = ''
    loginPasswordVisible.value = false
    registrationPasswordVisible.value = false
    userAccessDenied.value = false
    stats.ready = false
    stats.error = ''
    stats.data = normalizeStats(null)
    editingUserId.value = null
    exam.visible = false
    exam.attemptId = null
    exam.questions = []
    exam.drafts = {}
    exam.messages = []
    exam.percent = null
    exam.gradeCode = null
    lastSyncedAt.value = null
    syncError.value = ''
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
  loginPasswordVisible.value = false
  registrationPasswordVisible.value = false
}

/*
|--------------------------------------------------------------------------
| Экраны и профиль
|--------------------------------------------------------------------------
*/
const navItems = computed(() => {
  if (isManager.value) {
    return [
      { id: 'admin-users', label: 'Пользователи', icon: '◍' },
      { id: 'admin-subjects', label: 'Предметы', icon: '▤' },
      { id: 'admin-questions', label: 'Вопросы', icon: '✦' },
      { id: 'results', label: 'Результаты', icon: '◎' },
      { id: 'ai', label: 'ИИ', icon: '◇' },
    ]
  }

  return [
    { id: 'home', label: labels.value.catalog, icon: '◧' },
    { id: 'profile', label: 'Профиль', icon: '☺' },
  ]
})

function goScreen(next) {
  screen.value = next
  message.value = ''
  errorMessage.value = ''
  aiStatus.value = ''
  aiError.value = ''

  if (next === 'profile') {
    loadProfile()
  }

  if (typeof window !== 'undefined') {
    window.scrollTo({ top: 0, behavior: 'smooth' })
  }
}

function applyDefaultScreen() {
  if (isManager.value && ['home', 'profile'].includes(screen.value)) {
    screen.value = 'admin-users'
  }
}

const profileInitials = computed(() => {
  const source = (profile.value?.fullName || user.value?.name || '').trim()

  if (!source) return '?'

  return source
    .split(/\s+/)
    .slice(0, 2)
    .map((part) => part.charAt(0).toUpperCase())
    .join('')
})

const profileStats = computed(() => {
  const list = Array.isArray(attempts.value) ? attempts.value : []
  const graded = list.filter((attempt) => attempt.percent !== null && attempt.percent !== undefined)
  const passed = graded.filter((attempt) => attempt.passed === true || attempt.grade_code === '5' || (attempt.percent ?? 0) >= 60)
  const average = graded.length
    ? Math.round(graded.reduce((sum, attempt) => sum + Number(attempt.percent || 0), 0) / graded.length)
    : 0

  return { total: list.length, passed: passed.length, average }
})

async function openDiscipline(subject, assessment = null) {
  discipline.value = subject
  disciplineAssessments.value = publishedAssessments(subject)
  const target = assessment || chosenStudentAssessment(subject)
  disciplineAssessmentId.value = target?.id || ''
  disciplineMaterials.value = []
  disciplineLoading.value = true
  screen.value = 'discipline'
  message.value = ''
  errorMessage.value = ''

  if (typeof window !== 'undefined') {
    window.scrollTo({ top: 0, behavior: 'smooth' })
  }

  await loadDisciplineMaterials()
}

async function loadDisciplineMaterials() {
  if (!discipline.value) return

  disciplineLoading.value = true

  try {
    const result = await apiRequest(
      `/api/mobile/subjects/${discipline.value.id}/materials${assessmentQuery(disciplineAssessmentId.value)}`,
    )
    disciplineMaterials.value = result.data || []
    materialsMeta.value = { chunks: Number(result.meta?.chunksCount || 0) }
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    disciplineLoading.value = false
  }
}

function selectDisciplineAssessment(assessmentId) {
  disciplineAssessmentId.value = assessmentId || ''
  loadDisciplineMaterials()
}

function selectedDisciplineAssessment() {
  return disciplineAssessments.value.find(
    (assessment) => assessment.id === disciplineAssessmentId.value,
  ) || null
}

function subjectAttemptsCount(subjectId, assessmentId = null) {
  return disciplineHistory(subjectId, assessmentId).length
}

function disciplineHistory(subjectId, assessmentId = null) {
  return (attempts.value || []).filter((attempt) => {
    if ((attempt.subject_id ?? attempt.subjectId) !== subjectId) return false
    if (!assessmentId) return true
    return (attempt.assessment_id ?? attempt.assessmentId ?? null) === assessmentId
  })
}

function disciplineBest(subjectId, assessmentId = null) {
  const graded = disciplineHistory(subjectId, assessmentId).filter((attempt) => attempt.percent !== null && attempt.percent !== undefined)

  if (graded.length === 0) return null

  return Math.round(Math.max(...graded.map((attempt) => Number(attempt.percent || 0))))
}

async function loadProfile() {
  if (!user.value) return

  profileLoading.value = true

  try {
    const result = await apiRequest('/api/mobile/me')
    profile.value = result.data
    profileName.value = result.data.fullName || user.value.name || ''
    profileDirection.value = result.data.directionId || ''
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    profileLoading.value = false
  }
}

async function saveProfile() {
  if (!profileName.value.trim()) return

  profileSaving.value = true
  message.value = ''
  errorMessage.value = ''

  try {
    const result = await apiRequest('/api/mobile/me', {
      method: 'PATCH',
      body: {
        full_name: profileName.value.trim(),
        direction_id: profileDirection.value || null,
      },
    })

    profile.value = result.data || profile.value
    if (user.value) {
      user.value = { ...user.value, name: result.data?.fullName || profileName.value.trim() }
    }
    message.value = 'Профиль сохранён.'
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    profileSaving.value = false
  }
}

async function changeOwnPassword() {
  passwordSaving.value = true
  message.value = ''
  errorMessage.value = ''

  try {
    await apiRequest('/api/mobile/me/password', {
      method: 'POST',
      body: {
        current_password: passwordForm.current_password,
        password: passwordForm.password,
        password_confirmation: passwordForm.password_confirmation,
      },
    })

    passwordForm.current_password = ''
    passwordForm.password = ''
    passwordForm.password_confirmation = ''
    message.value = 'Пароль изменён. Остальные сеансы завершены.'
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    passwordSaving.value = false
  }
}

async function deleteOwnAccount() {
  deleteAccountBusy.value = true
  message.value = ''
  errorMessage.value = ''

  try {
    await apiRequest('/api/mobile/auth/delete-account', { method: 'POST' })
    deleteAccountArmed.value = false
    await logout()
  } catch (error) {
    errorMessage.value = getErrorMessage(error)
  } finally {
    deleteAccountBusy.value = false
  }
}

/*
|--------------------------------------------------------------------------
| Синхронизация с сервером
|--------------------------------------------------------------------------
| Одни и те же таблицы пишут веб-админка, Android и iOS. Поэтому списки
| перечитываются с сервера: вручную кнопкой «Обновить» и автоматически,
| пока вкладка видима и пользователь авторизован. Во время экрана
| экзамена автообновление приостановлено, чтобы не сбивать ответ.
*/
async function loadWorkspace() {
  if (!user.value) return false

  const results = await Promise.all([
    loadSubjects({ silent: true }),
    loadAttempts({ silent: true }),
    loadAdminSubjects({ silent: true }),
    loadAdminUsers({ silent: true }),
    loadAdminExtras({ syncForm: true, silent: true }),
  ])

  // Статистика не влияет на «связь с сервером»: её ошибку показывает
  // собственный блок, а не подсказка рядом с кнопкой «Обновить».
  if (isManager.value) await loadStats()

  if (results.every(Boolean)) {
    lastSyncedAt.value = new Date()
    syncError.value = ''
    return true
  }

  syncError.value = 'Нет связи с сервером: показаны последние загруженные данные.'
  return false
}

async function refreshPart(path, apply, errors) {
  try {
    const result = await apiRequest(path)
    apply(result.data)
  } catch (error) {
    errors.push(error)
  }
}

// Фоновое обновление списка попыток с сохранением meta (без спиннера).
async function refreshAttempts(errors) {
  try {
    applyAttemptsPayload(await apiRequest(`/api/attempts${attemptQueryString()}`))
  } catch (error) {
    errors.push(error)
  }
}

async function syncVisibleData() {
  if (!user.value || refreshing.value || busy.value) return
  // Экран экзамена активен — не трогаем данные, чтобы не сбить ответ.
  if (exam.visible || examTyping.value) return

  refreshing.value = true
  const errors = []
  const isManagerRole = isManager.value

  const jobs = [
    refreshPart('/api/me', (data) => { user.value = data }, errors),
    refreshPart('/api/subjects', (data) => { subjects.value = data }, errors),
    refreshAttempts(errors),
  ]

  if (isManagerRole) {
    jobs.push(
      refreshPart('/api/admin/subjects', (data) => { adminSubjects.value = data }, errors),
      loadAdminUsers({ silent: true }).then((ok) => {
        if (!ok) errors.push(new Error('Не удалось обновить пользователей.'))
      }),
      loadAdminExtras({ syncForm: false, silent: true }).then((ok) => {
        if (!ok) errors.push(new Error('Не удалось обновить настройки ИИ.'))
      }),
      // Ошибку статистики показывает её собственный блок, а не подсказка
      // о связи с сервером.
      loadStats(),
    )

    if (questionsSubjectId.value) {
      jobs.push(
        loadQuestions(questionsSubjectId.value, { silent: true }).then((ok) => {
          if (!ok) errors.push(new Error('Не удалось обновить вопросы.'))
        }),
      )
    }

    if (materialsSubjectId.value) {
      jobs.push(
        loadMaterials(materialsSubjectId.value, { silent: true }).then((ok) => {
          if (!ok) errors.push(new Error('Не удалось обновить материалы.'))
        }),
      )
    }
  }

  try {
    await Promise.all(jobs)
  } catch (error) {
    // Сюда попадаем только при неожиданной ошибке вне apiRequest.
    errors.push(error)
  } finally {
    refreshing.value = false
  }

  if (errors.length > 0) {
    syncError.value = errors.some(isAuthError)
      ? 'Сессия истекла: данные больше не обновляются. Войдите снова.'
      : 'Нет связи с сервером: показаны последние загруженные данные.'
  } else {
    syncError.value = ''
    lastSyncedAt.value = new Date()
  }
}

function stopAutoRefresh() {
  if (autoRefreshTimer !== null) {
    clearInterval(autoRefreshTimer)
    autoRefreshTimer = null
  }
}

function startAutoRefresh() {
  if (typeof window === 'undefined') return

  stopAutoRefresh()
  autoRefreshTimer = window.setInterval(() => {
    if (typeof document === 'undefined' || document.visibilityState !== 'visible') return
    if (exam.visible) return
    syncVisibleData()
  }, REFRESH_INTERVAL_MS)
}

function handleVisibilityChange() {
  if (typeof document === 'undefined' || document.visibilityState !== 'visible') return
  if (!user.value || exam.visible) return

  const lastSync = lastSyncedAt.value ? lastSyncedAt.value.getTime() : 0
  if (Date.now() - lastSync < 5000) return

  syncVisibleData()
}

/*
|--------------------------------------------------------------------------
| Голос: диктовка ответа и озвучивание вопроса
|--------------------------------------------------------------------------
| Разрешение на микрофон запрашивается только по явной кнопке, после
| короткого объяснения. При отсутствии Web Speech API блоки скрыты.
*/
const voice = reactive({
  recognitionSupported: false,
  synthesisSupported: false,
  listening: false,
  speaking: false,
  permission: 'prompt',
  error: '',
  interim: '',
})

let recognition = null

function detectVoiceSupport() {
  if (typeof window === 'undefined') return
  const Recognition = window.SpeechRecognition || window.webkitSpeechRecognition
  voice.recognitionSupported = Boolean(Recognition)
  voice.synthesisSupported = typeof window.speechSynthesis !== 'undefined'
    && typeof window.SpeechSynthesisUtterance !== 'undefined'
}

async function requestMicrophone() {
  if (typeof navigator === 'undefined' || !navigator.mediaDevices?.getUserMedia) {
    voice.error = 'Браузер не поддерживает доступ к микрофону.'
    return false
  }

  try {
    const stream = await navigator.mediaDevices.getUserMedia({ audio: true })
    stream.getTracks().forEach((track) => track.stop())
    voice.permission = 'granted'
    voice.error = ''
    return true
  } catch {
    voice.permission = 'denied'
    voice.error = 'Микрофон недоступен: разрешение не выдано или устройство занято.'
    return false
  }
}

async function toggleDictation() {
  if (voice.listening) {
    stopDictation()
    return
  }

  if (!voice.recognitionSupported) return

  if (voice.permission !== 'granted') {
    const granted = await requestMicrophone()
    if (!granted) return
  }

  startDictation()
}

function appendDictation(text) {
  const current = exam.drafts[exam.position] ?? ''
  const separator = current && !/\s$/.test(current) ? ' ' : ''
  exam.drafts[exam.position] = `${current}${separator}${text}`
  examTyping.value = true
  persistExamDrafts()
}

function startDictation() {
  const Recognition = window.SpeechRecognition || window.webkitSpeechRecognition
  if (!Recognition) return

  stopDictation()

  recognition = new Recognition()
  recognition.lang = 'ru-RU'
  recognition.interimResults = true
  recognition.continuous = false
  recognition.maxAlternatives = 1

  recognition.onstart = () => {
    voice.listening = true
    voice.error = ''
    voice.interim = ''
  }

  recognition.onresult = (event) => {
    let finalText = ''
    let interim = ''

    for (let index = event.resultIndex; index < event.results.length; index += 1) {
      const result = event.results[index]
      if (result.isFinal) finalText += result[0].transcript
      else interim += result[0].transcript
    }

    voice.interim = interim.trim()
    if (finalText.trim()) appendDictation(finalText.trim())
  }

  recognition.onerror = (event) => {
    voice.listening = false
    voice.interim = ''

    if (event.error === 'not-allowed' || event.error === 'service-not-allowed') {
      voice.permission = 'denied'
      voice.error = 'Браузеру запрещён доступ к микрофону.'
    } else if (event.error === 'no-speech') {
      voice.error = 'Речь не распознана — попробуйте ещё раз.'
    } else {
      voice.error = 'Не удалось распознать речь. Проверьте микрофон.'
    }
  }

  recognition.onend = () => {
    voice.listening = false
    voice.interim = ''
  }

  try {
    recognition.start()
  } catch {
    voice.error = 'Не удалось запустить диктовку.'
  }
}

function stopDictation() {
  if (recognition) {
    try {
      recognition.stop()
    } catch {
      // Распознавание уже остановлено.
    }
    recognition = null
  }
  voice.listening = false
  voice.interim = ''
}

function speakQuestion() {
  if (!voice.synthesisSupported || !examQuestion.value) return

  window.speechSynthesis.cancel()

  const utterance = new window.SpeechSynthesisUtterance(examQuestion.value.text)
  utterance.lang = 'ru-RU'
  utterance.rate = 0.95

  const russianVoice = window.speechSynthesis
    .getVoices()
    .find((item) => /^ru/i.test(item.lang))
  if (russianVoice) utterance.voice = russianVoice

  utterance.onstart = () => { voice.speaking = true }
  utterance.onend = () => { voice.speaking = false }
  utterance.onerror = () => { voice.speaking = false }

  window.speechSynthesis.speak(utterance)
}

function stopSpeaking() {
  if (voice.synthesisSupported) window.speechSynthesis.cancel()
  voice.speaking = false
}

function toggleSpeakQuestion() {
  if (voice.speaking) stopSpeaking()
  else speakQuestion()
}

/*
|--------------------------------------------------------------------------
| Утилиты отображения
|--------------------------------------------------------------------------
*/
function formatDate(value) {
  if (!value) return '—'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? '—' : date.toLocaleString('ru-RU')
}

function formatPercent(value) {
  return value === null || value === undefined ? '—' : `${Math.round(value)}%`
}

// Русские формы множественного числа: 1 символ, 2 символа, 5 символов.
function pluralRu(count, forms) {
  const absolute = Math.abs(Number(count) || 0) % 100
  const last = absolute % 10

  if (absolute > 10 && absolute < 20) return forms[2]
  if (last > 1 && last < 5) return forms[1]
  if (last === 1) return forms[0]
  return forms[2]
}

function attemptPercent(attempt) {
  const percent = attempt?.percent ?? attempt?.result?.percent
  return typeof percent === 'number' ? Math.round(percent) : null
}

function normalizeComparable(value) {
  return String(value || '')
    .toLowerCase()
    .replace(/[ё]/g, 'е')
    .replace(/[^a-zа-я0-9]+/g, ' ')
    .trim()
}

function pointAiResult(question, point) {
  return (question?.pointResults || []).find(
    (result) => Number(result.position) === Number(point?.position),
  ) || null
}

function pointAiStatus(question, point) {
  return pointAiResult(question, point)?.status || null
}

function pointAiLabel(status) {
  return { full: 'Засчитан', partial: 'Частично', none: 'Не засчитан' }[status] || ''
}

function pointAiEvidence(question, point) {
  return pointAiResult(question, point)?.evidence || ''
}

function pointIsHit(question, point) {
  const answer = normalizeComparable(question?.answer)
  const quote = normalizeComparable(point?.quote)

  if (!answer || !quote || quote.length < 8) return false

  return answer.includes(quote)
}

function attemptGrade(attempt) {
  return attempt?.grade_code || attempt?.gradeCode || attempt?.result?.gradeCode || null
}

/*
|--------------------------------------------------------------------------
| Жизненный цикл
|--------------------------------------------------------------------------
*/
onMounted(async () => {
  themeMode.value = preferredTheme()
  detectVoiceSupport()
  loadDirections()

  if (typeof document !== 'undefined') {
    document.addEventListener('visibilitychange', handleVisibilityChange)
  }

  try {
    const result = await apiRequest('/api/me')
    user.value = result.data
    applyDefaultScreen()
    await loadWorkspace()
    await restoreExam()
    startAutoRefresh()
  } catch {
    // Неавторизованный пользователь увидит форму входа.
  }
})

onBeforeUnmount(() => {
  stopAutoRefresh()
  stopExamClock()
  stopDictation()
  stopSpeaking()

  if (typeof document !== 'undefined') {
    document.removeEventListener('visibilitychange', handleVisibilityChange)
  }
})
</script>


<template>
  <main class="page" :class="[`theme-${brandCode}`, `theme-${themeMode}`]">
    <section class="card">
      <header
        class="brand-header"
        :class="{
          'brand-header--auth': ritgAuthHeader,
          'brand-header--banner': ritgBannerHeader,
        }"
      >
        <div class="brand-lockup">
          <div class="brand-mark" aria-hidden="true">{{ brand.mark }}</div>

          <div class="brand-copy">
            <p class="brand-kicker">{{ headerCopy.kicker }}</p>
            <h1>{{ headerCopy.title }}</h1>
            <p class="brand-subtitle">{{ headerCopy.subtitle }}</p>
          </div>
        </div>

        <div class="header-tools">
          <button
            class="ghost-button theme-toggle"
            type="button"
            :aria-pressed="themeMode === 'dark'"
            :title="themeMode === 'dark' ? 'Светлая тема' : 'Тёмная тема'"
            @click="toggleTheme"
          >
            {{ themeMode === 'dark' ? '☀' : '☾' }}
          </button>

          <button
            v-if="user"
            class="ghost-button"
            type="button"
            :disabled="busy"
            @click="logout"
          >
            Выйти
          </button>
        </div>
      </header>

      <template v-if="user">
        <nav v-if="!exam.visible" class="app-nav" aria-label="Разделы">
          <button
            v-for="item in navItems"
            :key="item.id"
            type="button"
            class="app-nav__item"
            :class="{ active: screen === item.id || (item.id === 'home' && screen === 'results') }"
            :aria-current="screen === item.id || (item.id === 'home' && screen === 'results') ? 'page' : undefined"
            @click="goScreen(item.id)"
          >
            <span class="app-nav__icon" aria-hidden="true">{{ item.icon }}</span>
            <span>{{ item.label }}</span>
          </button>
        </nav>

        <div v-show="screen === 'home' && !exam.visible" class="welcome-block">
          <div>
            <p class="section-kicker">Личный кабинет</p>
            <h2>Здравствуйте, {{ user.name }}!</h2>
            <p>Вы вошли как <strong>{{ roleLabel(user.role) }}</strong>.</p>
          </div>

          <div class="welcome-side">
            <p class="user-email">{{ user.email }}</p>
            <div class="sync-tools">
              <button
                v-if="!isManager"
                class="secondary-button"
                type="button"
                title="Открыть историю попыток"
                :disabled="exam.visible"
                @click="goScreen('results')"
              >
                Мои попытки
              </button>
              <button
                class="secondary-button"
                type="button"
                title="Запросить свежие данные с сервера"
                :disabled="refreshing || busy || exam.visible"
                @click="syncVisibleData"
              >
                {{ refreshing ? 'Обновляем…' : 'Обновить' }}
              </button>
              <span v-if="exam.visible" class="sync-hint">
                Автообновление приостановлено на время {{ labels.examGenitive }}.
              </span>
              <span v-else-if="syncError" class="sync-hint sync-hint--error">
                {{ syncError }}
              </span>
              <span v-else-if="lastSyncLabel" class="sync-hint">
                Обновлено в {{ lastSyncLabel }}
              </span>
            </div>
          </div>
        </div>

        <div v-if="isManager && stats.ready" v-show="screen === 'home' && !exam.visible" class="kpi-grid home-kpi">
          <article class="kpi-card">
            <strong class="kpi-value">{{ stats.data.totals.attempts }}</strong>
            <span>Попыток</span>
          </article>
          <article class="kpi-card">
            <strong class="kpi-value">{{ stats.data.totals.students }}</strong>
            <span>Студентов</span>
          </article>
          <article class="kpi-card kpi-card--accent">
            <strong class="kpi-value">{{ formatPercent(stats.data.totals.averagePercent) }}</strong>
            <span>Средний балл</span>
          </article>
          <article class="kpi-card" :class="{ 'kpi-card--warning': stats.data.totals.needsReview > 0 }">
            <strong class="kpi-value">{{ stats.data.totals.needsReview }}</strong>
            <span>На проверке</span>
          </article>
        </div>

        <!-- Экран экзамена: серверная попытка с N вопросами. -->
        <section
          v-if="exam.visible"
          id="exam-shell"
          class="exam-shell"
          :class="{ 'exam-shell--finished': examFinished }"
        >
          <header class="exam-head">
            <div class="exam-head-copy">
              <p class="section-kicker">{{ labels.exam }}</p>
              <h2>{{ exam.subjectName || labels.exam }}</h2>
              <p v-if="exam.assessmentName" class="exam-assessment-name">{{ exam.assessmentName }}</p>
              <p v-if="exam.readOnly" class="muted">
                Режим просмотра<template v-if="exam.userName"> · {{ exam.userName }}</template><template v-if="exam.userEmail"> · {{ exam.userEmail }}</template>
              </p>
              <p v-else class="muted">
                Отвечайте на вопросы в любом порядке. Ответ можно изменить, пока попытка не завершена.
              </p>
              <p v-if="exam.startedAt && !examFinished" class="muted exam-meta-line">
                Начато {{ formatDate(exam.startedAt) }}<template v-if="exam.expiresAt"> · окно доступа до {{ formatDate(exam.expiresAt) }}</template>
              </p>
            </div>

            <div class="exam-head-side">
              <div
                v-if="exam.hasTimer && !examFinished"
                class="exam-timer"
                :class="{ 'exam-timer--warning': examTimeWarning }"
                role="timer"
                aria-live="off"
              >
                <span class="exam-timer-label">
                  {{ examTimeWarning ? 'Меньше 5 минут' : 'Осталось' }}
                </span>
                <strong>{{ formatClock(exam.remainingSeconds) }}</strong>
              </div>
              <span v-else class="status-chip" :class="statusClass(exam.status)">
                {{ examStatusText }}
              </span>

              <button class="ghost-button" type="button" @click="closeExam">
                Свернуть
              </button>
            </div>
          </header>

          <template v-if="examQuestionCount">
            <div class="exam-progress">
              <div class="exam-progress-top">
                <strong>Вопрос {{ exam.position }} из {{ examQuestionCount }}</strong>
                <span class="muted">
                  Отвечено: {{ exam.answeredCount }} · пропущено: {{ exam.skippedCount }} · без ответа: {{ examUnansweredCount }}
                </span>
              </div>
              <div
                class="progress-track"
                role="progressbar"
                :aria-valuenow="examProgress"
                aria-valuemin="0"
                aria-valuemax="100"
                :aria-label="`Обработано вопросов: ${examProgress}%`"
              >
                <span class="progress-fill" :style="{ width: `${examProgress}%` }" />
              </div>
            </div>

            <div class="exam-navigator" role="group" aria-label="Навигация по вопросам">
              <button
                v-for="question in exam.questions"
                :key="question.position"
                type="button"
                class="nav-cell"
                :class="[`is-${String(question.status).replace(/_/g, '-')}`, { 'is-current': question.position === exam.position }]"
                :aria-current="question.position === exam.position ? 'step' : undefined"
                :aria-label="`Вопрос ${question.position}: ${statusLabel(question.status)}`"
                @click="goToQuestion(question.position)"
              >
                {{ question.position }}
              </button>
            </div>

            <div class="exam-legend" aria-hidden="true">
              <span class="legend-item"><span class="legend-dot legend-dot--answered" />отвечен</span>
              <span class="legend-item"><span class="legend-dot legend-dot--skipped" />пропущен</span>
              <span class="legend-item"><span class="legend-dot legend-dot--todo" />без ответа</span>
              <span class="legend-item"><span class="legend-dot legend-dot--current" />текущий</span>
            </div>

            <article v-if="examQuestion" class="exam-question">
              <div class="exam-question-head">
                <span class="exam-question-number">{{ examQuestion.position }}</span>
                <div class="exam-question-meta">
                  <span class="chip">{{ examQuestion.maxScore }} {{ pluralRu(examQuestion.maxScore, ['балл', 'балла', 'баллов']) }}</span>
                  <span class="chip chip--muted">{{ statusLabel(examQuestion.status) }}</span>
                </div>
                <button
                  v-if="voice.synthesisSupported"
                  class="icon-button"
                  type="button"
                  :aria-pressed="voice.speaking"
                  @click="toggleSpeakQuestion"
                >
                  {{ voice.speaking ? 'Остановить чтение' : 'Прослушать вопрос' }}
                </button>
              </div>

              <p class="exam-question-text">{{ examQuestion.text }}</p>

              <p v-if="examQuestion.score !== null" class="exam-question-score">
                Балл за вопрос: {{ examQuestion.score }} из {{ examQuestion.maxScore }}
              </p>
              <p v-if="examQuestion.feedback" class="exam-feedback">
                {{ examQuestion.feedback }}
              </p>

              <template v-if="examCanAnswer">
                <label class="exam-answer-label" for="exam-answer">Ваш ответ</label>
                <textarea
                  id="exam-answer"
                  class="exam-answer"
                  :value="examCurrentDraft"
                  rows="6"
                  maxlength="10000"
                  placeholder="Сформулируйте ответ по существу вопроса…"
                  @input="onDraftInput"
                  @focus="examTyping = true"
                  @blur="examTyping = false"
                  @keydown="onDraftKeydown"
                />

                <div class="exam-answer-foot">
                  <span class="muted">{{ examDraftLength }} {{ pluralRu(examDraftLength, ['символ', 'символа', 'символов']) }} · Ctrl+Enter — ответить</span>

                  <span v-if="voice.listening" class="voice-indicator">
                    <span class="voice-dot" aria-hidden="true" />
                    Слушаю…<span v-if="voice.interim"> {{ voice.interim }}</span>
                  </span>
                  <span v-if="voice.error" class="voice-error">{{ voice.error }}</span>

                  <button
                    v-if="voice.recognitionSupported"
                    class="secondary-button"
                    type="button"
                    :disabled="exam.submitting"
                    @click="toggleDictation"
                  >
                    {{ voice.listening ? 'Остановить диктовку' : 'Надиктовать ответ' }}
                  </button>
                </div>

                <p v-if="voice.recognitionSupported && voice.permission !== 'granted'" class="voice-hint">
                  Диктовка использует распознавание речи браузера. При первом запуске браузер
                  спросит разрешение на микрофон — запись обрабатывается на устройстве и не
                  отправляется на сервер платформы.
                  <button class="link-button" type="button" @click="requestMicrophone">
                    Разрешить микрофон
                  </button>
                </p>
              </template>
            </article>

            <p v-if="exam.note" class="exam-note" :class="`exam-note--${exam.noteKind}`" role="status">
              {{ exam.note }}
            </p>

            <div v-if="examCanAnswer" class="exam-actions">
              <button
                class="secondary-button"
                type="button"
                :disabled="exam.submitting || exam.position <= 1"
                @click="goToQuestion(exam.position - 1)"
              >
                Назад
              </button>
              <button
                class="secondary-button"
                type="button"
                :disabled="exam.submitting || exam.position >= examQuestionCount"
                @click="goToQuestion(exam.position + 1)"
              >
                Вперёд
              </button>

              <span class="exam-actions-spacer" />

              <button
                class="ghost-button"
                type="button"
                :disabled="exam.submitting"
                @click="skipQuestion"
              >
                Пропустить
              </button>
              <button
                type="button"
                :disabled="exam.submitting || !examDraftLength"
                @click="submitAnswer"
              >
                {{ exam.submitting ? 'Сохраняем…' : 'Ответить' }}
              </button>
              <button
                class="danger-button"
                type="button"
                :disabled="exam.completing"
                @click="exam.confirmOpen = true"
              >
                Завершить {{ labels.examAccusative }}
              </button>
            </div>

            <!-- Подтверждение завершения: не window.confirm, чтобы не терять контекст. -->
            <div
              v-if="exam.confirmOpen"
              class="exam-confirm"
              role="dialog"
              aria-modal="true"
              aria-labelledby="exam-confirm-title"
            >
              <h3 id="exam-confirm-title">Завершить {{ labels.examAccusative }}?</h3>
              <p>
                Отвечено {{ exam.answeredCount }} из {{ examQuestionCount }}, пропущено
                {{ exam.skippedCount }}. Вопросы без ответа получат 0 баллов, изменить
                ответы после завершения будет нельзя.
              </p>
              <div class="button-row">
                <button
                  class="danger-button"
                  type="button"
                  :disabled="exam.completing"
                  @click="completeExam()"
                >
                  {{ exam.completing ? 'Отправляем…' : 'Да, завершить' }}
                </button>
                <button
                  class="secondary-button"
                  type="button"
                  @click="exam.confirmOpen = false"
                >
                  Продолжить
                </button>
              </div>
            </div>
          </template>

          <p v-else class="exam-empty">
            Сервер не вернул вопросы этой попытки. Обновите данные позже или сообщите
            преподавателю — ответы отправлять некуда.
          </p>

          <!-- Итог: только серверные цифры. -->
          <section v-if="examFinished" class="exam-result">
            <div class="exam-result-main">
              <span class="exam-result-percent">{{ examPercentText }}</span>
              <div>
                <p class="section-kicker">Результат сервера</p>
                <h3>{{ examGradeText ? `Оценка: ${examGradeText}` : 'Оценка не выставлена' }}</h3>
                <p v-if="exam.earnedPoints !== null" class="muted">
                  Баллы: {{ exam.earnedPoints }} из {{ exam.maxPoints ?? '—' }}
                  · отвечено {{ exam.answeredCount }} · пропущено {{ exam.skippedCount }}
                  · без ответа {{ examUnansweredCount }}
                </p>
                <p v-if="exam.needsReview" class="exam-review-note">
                  Часть ответов требует дополнительной проверки преподавателем.
                </p>
              </div>
            </div>

            <div class="exam-review-list">
              <article
                v-for="question in exam.questions"
                :key="question.position"
                class="exam-review-item"
              >
                <div class="exam-review-head">
                  <strong>Вопрос {{ question.position }}</strong>
                  <span class="chip chip--muted">{{ statusLabel(question.status) }}</span>
                  <span class="chip">
                    {{ question.score ?? 0 }} / {{ question.maxScore }}
                  </span>
                  <span v-if="question.needsReview" class="chip chip--warning">на проверке</span>
                </div>
                <p class="exam-review-text">{{ question.text }}</p>
                <p v-if="question.answer" class="exam-review-answer">
                  <span class="muted">Ответ:</span> {{ question.answer }}
                </p>
                <p v-else class="muted">Ответ не дан.</p>
                <p v-if="question.feedback" class="exam-feedback">{{ question.feedback }}</p>

                <ul v-if="question.points?.length" class="exam-points">
                  <li
                    v-for="point in question.points"
                    :key="point.position"
                    class="exam-points__item"
                    :class="pointAiStatus(question, point)
                      ? `exam-points__item--${pointAiStatus(question, point)}`
                      : { hit: pointIsHit(question, point) }"
                  >
                    <span class="exam-points__mark" aria-hidden="true">
                      {{ pointAiStatus(question, point) === 'full'
                        ? '✓'
                        : pointAiStatus(question, point) === 'partial'
                          ? '±'
                          : pointAiStatus(question, point) === 'none'
                            ? '✕'
                            : pointIsHit(question, point) ? '✓' : '·' }}
                    </span>
                    <span class="exam-points__text">{{ point.text }}</span>
                    <span
                      v-if="pointAiStatus(question, point)"
                      class="exam-points__status"
                      :class="`exam-points__status--${pointAiStatus(question, point)}`"
                    >
                      {{ pointAiLabel(pointAiStatus(question, point)) }}
                    </span>
                    <span v-if="Number(point.weight) !== 1" class="chip chip--muted">×{{ point.weight }}</span>
                    <small v-if="pointAiEvidence(question, point)" class="exam-points__evidence">
                      Ответ: {{ pointAiEvidence(question, point) }}
                    </small>
                  </li>
                </ul>
              </article>
            </div>
          </section>

          <!-- Журнал диалога: вопросы, ответы, комментарии проверки. -->
          <section class="exam-log">
            <button
              class="log-toggle"
              type="button"
              :aria-expanded="exam.logOpen"
              @click="exam.logOpen = !exam.logOpen"
            >
              <span>Журнал диалога</span>
              <span class="muted">{{ exam.messages.length }} {{ pluralRu(exam.messages.length, ['запись', 'записи', 'записей']) }} · {{ exam.logOpen ? 'свернуть' : 'показать' }}</span>
            </button>

            <div v-if="exam.logOpen" class="exam-log-body">
              <p v-if="exam.messages.length === 0" class="muted">
                Журнал пуст: сервер ещё не прислал сообщения попытки.
              </p>
              <article
                v-for="entry in exam.messages"
                :key="entry.id"
                class="exam-log-item"
                :class="`exam-log-item--${entry.role}`"
              >
                <strong>{{ entry.role === 'user' ? 'Ответ участника' : 'Вопрос и комментарий' }}</strong>
                <p>{{ entry.content }}</p>
                <small>{{ formatDate(entry.createdAt) }}</small>
              </article>
            </div>
          </section>
        </section>

        <!-- Админка и преподавательский кабинет. -->
        <section v-if="isManager" v-show="screen === 'admin-subjects' && !exam.visible" class="admin-section">
          <div class="section-heading">
            <span class="section-number">{{ sectionNo.subjects }}</span>
            <div>
              <p class="section-kicker">Рабочая область</p>
              <h2>Управление предметами</h2>
            </div>
          </div>

          <p v-if="!isAdmin" class="role-note">
            Вы вошли как {{ labels.staffRole.toLowerCase() }}: доступны редактирование предметов,
            вопросов, материалов, дедлайнов и настроек ИИ. Создание и удаление предметов,
            а также управление пользователями доступно только администратору.
          </p>

          <div class="section-actions section-actions--center">
            <button v-if="isAdmin" type="button" @click="openSubjectCreate">
              Добавить предмет
            </button>
          </div>

          <div v-if="subjectDialogOpen" class="modal-backdrop" @click.self="closeSubjectDialog">
            <div class="modal" role="dialog" aria-modal="true" aria-labelledby="subject-dialog-title">
              <header class="modal-head">
                <h3 id="subject-dialog-title">{{ editingSubjectId ? 'Редактировать предмет' : 'Новый предмет' }}</h3>
                <button class="modal-close" type="button" aria-label="Закрыть" @click="closeSubjectDialog">×</button>
              </header>

              <form class="subject-form" @submit.prevent="saveSubject">
                <label>
                  Название
                  <input v-model.trim="subjectForm.name" type="text" maxlength="255" required>
                </label>

                <label>
                  Описание
                  <textarea v-model="subjectForm.description" rows="3" maxlength="10000" />
                </label>

                <div class="field-grid">
                  <label>
                    Вопросов в попытке
                    <input v-model.number="subjectForm.questions_count" type="number" min="1" max="500">
                  </label>

                  <label>
                    Время на попытку, мин
                    <input v-model.number="subjectForm.duration_minutes" type="number" min="1" max="1440">
                  </label>
                </div>

                <div class="field-grid">
                  <label>
                    Доступ с
                    <input v-model="subjectForm.available_from" type="datetime-local">
                    <small class="muted">Пустое поле — без ограничения.</small>
                  </label>

                  <label>
                    Дедлайн (можно начать до)
                    <input v-model="subjectForm.available_until" type="datetime-local">
                    <small class="muted">Пустое поле — без дедлайна.</small>
                  </label>
                </div>

                <div class="field-grid">
                  <label>
                    Лимит попыток
                    <input
                      v-model="subjectForm.max_attempts"
                      type="number"
                      min="1"
                      placeholder="Без ограничения"
                    >
                  </label>

                  <label>
                    Статус
                    <select v-model="subjectForm.status">
                      <option value="published">Опубликован</option>
                      <option value="draft">Черновик</option>
                      <option value="archived">Архив</option>
                    </select>
                  </label>
                </div>

                <label class="checkbox-label">
                  <input v-model="subjectForm.is_active" type="checkbox">
                  Предмет активен и доступен обучающимся
                </label>

                <div class="button-row">
                  <button :disabled="busy" type="submit">
                    {{ busy ? 'Сохраняем…' : editingSubjectId ? 'Сохранить изменения' : 'Создать предмет' }}
                  </button>
                  <button class="secondary-button" type="button" @click="closeSubjectDialog">
                    Отмена
                  </button>
                </div>
              </form>
            </div>
          </div>

          <p v-else class="muted">
            Чтобы изменить предмет, выберите его в списке и нажмите «Изменить».
            Создание новых предметов доступно администратору.
          </p>

          <div v-if="assessmentDialogOpen" class="modal-backdrop" @click.self="closeAssessmentDialog">
            <div class="modal" role="dialog" aria-modal="true" aria-labelledby="assessment-dialog-title">
              <header class="modal-head">
                <h3 id="assessment-dialog-title">{{ assessmentForm.id ? 'Редактировать тест' : 'Новый тест' }}</h3>
                <button class="modal-close" type="button" aria-label="Закрыть" @click="closeAssessmentDialog">×</button>
              </header>

              <form class="subject-form" @submit.prevent="saveAssessment">
                <label>
                  Название теста
                  <input v-model.trim="assessmentForm.name" type="text" maxlength="255" required>
                </label>

                <label>
                  Описание
                  <textarea v-model="assessmentForm.description" rows="3" maxlength="10000" />
                </label>

                <div class="field-grid">
                  <label>
                    Код (необязательно)
                    <input v-model.trim="assessmentForm.code" type="text" maxlength="64">
                  </label>

                  <label>
                    Статус
                    <select v-model="assessmentForm.status">
                      <option value="published">Опубликован</option>
                      <option value="draft">Черновик</option>
                      <option value="archived">Архив</option>
                    </select>
                  </label>
                </div>

                <div class="field-grid">
                  <label>
                    Вопросов в попытке
                    <input v-model.number="assessmentForm.questions_count" type="number" min="1" max="500">
                  </label>

                  <label>
                    Время на попытку, мин
                    <input v-model.number="assessmentForm.duration_minutes" type="number" min="1" max="1440">
                  </label>
                </div>

                <div class="field-grid">
                  <label>
                    Проходной балл, %
                    <input v-model.number="assessmentForm.passing_score" type="number" min="0" max="100">
                  </label>

                  <label>
                    Лимит попыток
                    <input
                      v-model="assessmentForm.max_attempts"
                      type="number"
                      min="1"
                      placeholder="Без ограничения"
                    >
                  </label>
                </div>

                <div class="field-grid">
                  <label>
                    Доступ с
                    <input v-model="assessmentForm.available_from" type="datetime-local">
                    <small class="muted">Пустое поле — без ограничения.</small>
                  </label>

                  <label>
                    Дедлайн (можно начать до)
                    <input v-model="assessmentForm.available_until" type="datetime-local">
                    <small class="muted">Пустое поле — без дедлайна.</small>
                  </label>
                </div>

                <label class="checkbox-label">
                  <input v-model="assessmentForm.shuffle_questions" type="checkbox">
                  Перемешивать вопросы
                </label>

                <label class="checkbox-label">
                  <input v-model="assessmentForm.show_results_immediately" type="checkbox">
                  Показывать результат сразу после завершения
                </label>

                <p v-if="assessmentFormError" class="error" role="alert">{{ assessmentFormError }}</p>

                <div class="button-row">
                  <button :disabled="assessmentSaving" type="submit">
                    {{ assessmentSaving ? 'Сохраняем…' : assessmentForm.id ? 'Сохранить тест' : 'Создать тест' }}
                  </button>
                  <button class="secondary-button" type="button" @click="closeAssessmentDialog">
                    Отмена
                  </button>
                </div>
              </form>
            </div>
          </div>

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
                · {{ subject.status === 'draft' ? 'черновик' : subject.status === 'archived' ? 'архив' : 'опубликован' }}
                <span v-if="subject.max_attempts">
                  · Лимит попыток: {{ subject.max_attempts }}
                </span>
              </p>
              <p class="muted">
                Вопросов: {{ subject.questions_total ?? subject.questions_count ?? 0 }}
                · В попытке: {{ subject.questions_count }}
                · Время: {{ subject.duration_minutes }} мин
                <span v-if="subject.available_until">
                  · Дедлайн: {{ formatDate(subject.available_until) }}
                </span>
              </p>
              <p v-if="subject.material_original_name" class="muted">
                Учебный материал: {{ subject.material_original_name }}
                <span v-if="subject.material_uploaded_at">
                  · загружен {{ formatDate(subject.material_uploaded_at) }}
                </span>
                <button
                  class="link-button"
                  type="button"
                  :disabled="busy"
                  @click="deleteSubjectMaterial(subject)"
                >
                  Удалить файл
                </button>
              </p>
              <p v-else class="muted">Учебный материал ещё не загружен.</p>

              <div class="assessment-block">
                <div class="assessment-block__head">
                  <h4>Тесты предмета</h4>
                  <button
                    class="secondary-button"
                    type="button"
                    @click="openAssessmentCreate(subject)"
                  >
                    Добавить тест
                  </button>
                </div>

                <p v-if="subjectAssessments(subject).length === 0" class="muted">
                  Тестов пока нет.
                </p>

                <ul class="assessment-list">
                  <li
                    v-for="assessment in subjectAssessments(subject)"
                    :key="assessment.id"
                    class="assessment-card"
                  >
                    <div>
                      <p class="assessment-card__title">
                        <strong>{{ assessment.name }}</strong>
                        <span class="assessment-chip">{{ assessmentStatusLabel(assessment.status) }}</span>
                        <span v-if="assessment.isDefault" class="assessment-chip assessment-chip--default">
                          По умолчанию
                        </span>
                      </p>
                      <p class="muted">
                        Вопросов: {{ assessment.questionsTotal }}
                        · В попытке: {{ assessment.questionsCount }}
                        · Время: {{ assessment.durationMinutes }} мин
                        · Порог: {{ assessment.passingScore }}%
                      </p>
                      <p v-if="assessment.availableFrom || assessment.availableUntil" class="muted">
                        <span v-if="assessment.availableFrom">Доступ с {{ formatDate(assessment.availableFrom) }}</span>
                        <span v-if="assessment.availableUntil"> · до {{ formatDate(assessment.availableUntil) }}</span>
                      </p>
                    </div>
                    <div class="button-row">
                      <button
                        class="secondary-button"
                        type="button"
                        :disabled="busy || !assessment.id"
                        @click="manageAssessment(subject, assessment)"
                      >
                        Вопросы и материалы
                      </button>
                      <button
                        class="secondary-button"
                        type="button"
                        :disabled="busy || !assessment.id"
                        @click="openAssessmentEdit(subject, assessment)"
                      >
                        Изменить
                      </button>
                      <button
                        class="danger-button"
                        type="button"
                        :disabled="busy || assessment.isDefault || !assessment.id"
                        @click="deleteAssessment(subject, assessment)"
                      >
                        Удалить
                      </button>
                    </div>
                  </li>
                </ul>
              </div>
            </div>

            <form class="material-upload" @submit.prevent="uploadMaterial(subject)">
              <label>
                Учебный материал для генерации вопросов
                <input
                  :key="materialInputKeys[subject.id] || 0"
                  type="file"
                  accept=".pdf,.txt,.md,.doc,.docx"
                  :disabled="busy"
                  @change="selectMaterial(subject, $event)"
                >
                <small class="muted">
                  PDF, TXT, MD, DOC и DOCX, до 50 МБ. Сервер режет файл на фрагменты
                  для ИИ; в общий банк материалов он не попадает.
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
                v-if="isAdmin"
                class="danger-button"
                type="button"
                :disabled="busy"
                @click="deleteSubject(subject)"
              >
                Удалить
              </button>
            </div>
          </article>


        </section>

        <section v-if="isManager" v-show="screen === 'admin-users' && !exam.visible" class="admin-section">
          <section class="user-management">
            <div class="section-heading">
              <span class="section-number">{{ sectionNo.users }}</span>
              <div>
                <p class="section-kicker">Доступ и роли</p>
                <h2>Пользователи</h2>
              </div>
            </div>

            <label class="search-field">
              Поиск по ФИО, почте или роли
              <input v-model="userSearch" type="search" placeholder="Например, студент или @ulstu.ru">
            </label>

            <p v-if="userAccessDenied" class="role-note">
              Сервер не отдаёт список пользователей вашей роли (403). Раздел включится,
              когда backend разрешит просмотр преподавателю.
            </p>

            <div class="section-actions section-actions--center">
            <button v-if="isAdmin" type="button" @click="userDialogOpen = true">
              Добавить пользователя
            </button>
          </div>

          <div v-if="userDialogOpen" class="modal-backdrop" @click.self="userDialogOpen = false">
            <div class="modal" role="dialog" aria-modal="true" aria-labelledby="user-dialog-title">
              <header class="modal-head">
                <h3 id="user-dialog-title">Новый пользователь</h3>
                <button class="modal-close" type="button" aria-label="Закрыть" @click="userDialogOpen = false">×</button>
              </header>

            <form v-if="isAdmin" class="subject-form" @submit.prevent="addUser">
                  <div class="field-grid">
                  <label>
                    ФИО
                    <input
                      v-model.trim="newUserForm.name"
                      type="text"
                      maxlength="300"
                      required
                    >
                  </label>

                  <label>
                    Почта
                    <input
                      v-model.trim="newUserForm.email"
                      type="email"
                      required
                    >
                  </label>
                </div>

                <div class="field-grid">
                  <label>
                    Пароль
                    <input
                      v-model="newUserForm.password"
                      type="password"
                      minlength="8"
                      autocomplete="new-password"
                      required
                    >
                  </label>

                  <label>
                    Роль
                    <select v-model="newUserForm.role">
                      <option
                        v-for="role in availableRoles"
                        :key="role.value"
                        :value="role.value"
                      >
                        {{ role.label }}
                      </option>
                    </select>
                  </label>
                </div>

                <label>
                  Направление
                  <select v-model="newUserForm.direction_id">
                    <option value="">Не задано</option>
                    <option
                      v-for="direction in availableDirectionsForAdmin"
                      :key="direction.id"
                      :value="direction.id"
                    >
                      {{ direction.name }}
                    </option>
                  </select>
                </label>

                <button :disabled="busy" type="submit">
                  {{ busy ? 'Создаём…' : 'Добавить пользователя' }}
                </button>
              </form>
            </div>
          </div>

            <p v-if="adminUsers.length === 0 && !userAccessDenied" class="muted">
              Пользователей пока нет.
            </p>

            <article
              v-for="account in filteredAdminUsers"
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

              <label v-if="isAdmin" class="role-field">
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
              <p v-else class="muted">
                Роль: {{ roleLabel(account.role) }}
              </p>

              <div
                v-if="editingUserId === account.id"
                class="user-edit-form"
              >
                <label>
                  ФИО
                  <input
                    v-model.trim="userEditForm.name"
                    type="text"
                    maxlength="300"
                  >
                </label>

                <label>
                  Направление
                  <select v-model="userEditForm.direction_id">
                    <option value="">Не задано</option>
                    <option
                      v-for="direction in availableDirectionsForAdmin"
                      :key="direction.id"
                      :value="direction.id"
                    >
                      {{ direction.name }}
                    </option>
                  </select>
                </label>

                <div class="button-row">
                  <button
                    type="button"
                    :disabled="busy"
                    @click="saveUserEdit(account)"
                  >
                    {{ busy ? 'Сохраняем…' : 'Сохранить' }}
                  </button>
                  <button
                    class="secondary-button"
                    type="button"
                    :disabled="busy"
                    @click="cancelUserEdit"
                  >
                    Отмена
                  </button>
                </div>
              </div>

              <div v-if="isAdmin" class="button-row">
                <button
                  v-if="editingUserId !== account.id"
                  class="secondary-button"
                  type="button"
                  :disabled="busy"
                  @click="startUserEdit(account)"
                >
                  Изменить ФИО и направление
                </button>
                <button
                  class="danger-button"
                  type="button"
                  :disabled="busy || account.id === user.id"
                  @click="deleteUser(account)"
                >
                  Удалить
                </button>
              </div>
            </article>
          </section>
        </section>

        <section v-if="isManager" v-show="screen === 'admin-questions' && !exam.visible" class="admin-section">
          <div class="section-heading">
            <span class="section-number">{{ sectionNo.bank }}</span>
            <div>
              <p class="section-kicker">Общий банк</p>
              <h2>Вопросы, материалы и ИИ</h2>
              <p class="muted">
                Эти данные общие с Android-приложением: изменил здесь — увидел на телефоне, и наоборот.
              </p>
            </div>
          </div>

          <div class="question-subject-bar">
            <label>
              Предмет
              <select
                :value="questionsSubjectId"
                @change="loadQuestions($event.target.value)"
              >
                <option value="">Выберите предмет</option>
                <option
                  v-for="subject in adminSubjects"
                  :key="subject.external_id"
                  :value="subject.external_id"
                >
                  {{ subject.name }}
                </option>
              </select>
            </label>

            <label v-if="questionsSubjectId && questionAssessments.length > 1">
              Тест
              <select
                :value="questionsAssessmentId"
                @change="selectQuestionsAssessment($event.target.value)"
              >
                <option
                  v-for="assessment in questionAssessments"
                  :key="assessment.id"
                  :value="assessment.id"
                >
                  {{ assessment.name }}{{ assessment.isDefault ? ' (по умолчанию)' : '' }}
                </option>
              </select>
            </label>

            <button
              v-if="questionsSubjectId"
              type="button"
              @click="questionsDialogOpen = true"
            >
              Управление вопросами
            </button>
          </div>

          <div v-if="questionsDialogOpen" class="modal-backdrop" @click.self="questionsDialogOpen = false">
            <div class="modal modal--wide" role="dialog" aria-modal="true">
              <header class="modal-head">
                <h3>Вопросы: {{ questionsSubjectName }}</h3>
                <button class="modal-close" type="button" aria-label="Закрыть" @click="questionsDialogOpen = false">×</button>
              </header>

              <div class="question-manager">
            <form v-if="questionsSubjectId" class="subject-form" @submit.prevent="submitQuestionForm">
              <h3>{{ editingQuestionId ? 'Редактировать вопрос' : 'Добавить вопрос' }}</h3>

              <label>
                Текст вопроса
                <textarea v-model="questionForm.text" rows="3" maxlength="20000" required />
              </label>

              <div class="field-grid">
                <label>
                  Максимальный балл
                  <input v-model.number="questionForm.max_score" type="number" min="0.01" step="0.01">
                </label>

                <label>
                  Ключевые пункты: «пункт | цитата | вес» (вес необязателен)
                  <textarea v-model="questionForm.points" rows="4" />
                </label>
              </div>

              <div class="button-row">
                <button :disabled="busy" type="submit">
                  {{ busy ? 'Сохраняем…' : editingQuestionId ? 'Сохранить изменения' : 'Добавить в банк' }}
                </button>
                <button
                  v-if="editingQuestionId"
                  type="button"
                  class="secondary-button"
                  @click="resetQuestionForm"
                >
                  Отмена
                </button>
              </div>
            </form>

            <div v-if="questionsSubjectId" class="item">
              <h3>Вопросы выбранного предмета</h3>

              <div class="ai-generate">
                <label>
                  Сколько вопросов сгенерировать
                  <input v-model.number="aiGenerateCount" type="number" min="1" max="50">
                </label>
                <button type="button" :disabled="generationActive || busy" @click="startQuestionGeneration">
                  {{ generationActive ? 'Генерация идёт…' : 'Сгенерировать вопросы ИИ' }}
                </button>

                <template v-if="generationActive">
                  <div v-if="!generationCollapsed" class="generation-progress">
                    <div class="generation-progress__bar" :style="{ width: generationPercent + '%' }" />
                  </div>
                  <p v-if="!generationCollapsed" class="muted ai-generate__note">
                    {{ generationLabel }}. Генерация идёт на сервере: экран можно свернуть или уйти со
                    страницы — вопросы появятся в банке, когда модель закончит.
                  </p>
                  <p v-if="generationWarning" class="muted ai-generate__note ai-generate__warning">
                    {{ generationWarning }}
                  </p>
                  <span v-else class="generation-chip">{{ generationLabel }}</span>
                  <button type="button" class="ghost" @click="generationCollapsed = !generationCollapsed">
                    {{ generationCollapsed ? 'Показать прогресс' : 'Свернуть' }}
                  </button>
                  <button type="button" class="ghost" @click="cancelQuestionGeneration">
                    Отменить
                  </button>
                </template>

                <p v-else-if="aiGenerateNote" class="muted ai-generate__note">{{ aiGenerateNote }}</p>
              </div>

              <p v-if="adminQuestions.length === 0" class="muted">Вопросов пока нет.</p>
              <article
                v-for="question in adminQuestions"
                :key="question.id"
                class="item admin-item"
              >
                <div>
                  <p>{{ question.text }}</p>
                  <p class="muted">
                    Максимум: {{ question.maxScore }}
                    · Пунктов: {{ question.points?.length || 0 }}
                    · Статус: {{ question.status }}
                  </p>
                </div>
                <div class="button-row">
                  <button
                    class="secondary-button"
                    type="button"
                    :disabled="busy"
                    @click="startQuestionEdit(question)"
                  >
                    Изменить
                  </button>
                  <button
                    class="danger-button"
                    type="button"
                    :disabled="busy"
                    @click="deleteQuestion(question)"
                  >
                    Удалить
                  </button>
                </div>
              </article>
            </div>

              </div>
            </div>
          </div>

          <div v-if="materialsSubjectId" class="item">
            <h3>Материалы выбранного предмета</h3>
            <p class="muted">Фрагментов для генерации: {{ adminMaterialsMeta.chunks }}</p>
            <p class="muted">
              Общий банк материалов: те же файлы видит и Android-приложение.
            </p>

            <label v-if="materialAssessments.length > 1">
              Тест
              <select
                :value="materialsAssessmentId"
                @change="selectMaterialsAssessment($event.target.value)"
              >
                <option
                  v-for="assessment in materialAssessments"
                  :key="assessment.id"
                  :value="assessment.id"
                >
                  {{ assessment.name }}{{ assessment.isDefault ? ' (по умолчанию)' : '' }}
                </option>
              </select>
            </label>

            <form class="material-upload" @submit.prevent="uploadBankMaterial">
              <label>
                Добавить файл в общий банк
                <input
                  :key="`bank-${bankMaterialInputKeys[materialsSubjectId] || 0}`"
                  type="file"
                  accept=".pdf,.txt,.md,.doc,.docx,.ppt,.pptx"
                  :disabled="busy"
                  @change="selectBankMaterial($event)"
                >
                <small class="muted">
                  PDF, TXT, MD, DOC, DOCX, PPT, PPTX. Максимальный размер — 50 МБ.
                </small>
              </label>
              <button
                class="secondary-button"
                type="submit"
                :disabled="busy || !bankMaterialFiles[materialsSubjectId]"
              >
                {{ busy ? 'Загружаем…' : 'Загрузить в банк' }}
              </button>
            </form>

            <p v-if="adminMaterials.length === 0" class="muted">
              В общем банке материалов пока пусто.
            </p>
            <article
              v-for="material in adminMaterials"
              :key="material.id"
              class="item admin-item"
            >
              <div>
                <p>{{ material.originalName }}</p>
                <p class="muted">
                  {{ Math.round((material.sizeBytes || 0) / 1024) }} КБ
                  · {{ material.mimeType }}
                  · {{ material.status }}
                </p>
              </div>
              <div class="button-row">
                <button
                  class="secondary-button"
                  type="button"
                  @click="downloadMaterial(material)"
                >
                  Скачать
                </button>
                <button
                  class="danger-button"
                  type="button"
                  :disabled="busy"
                  @click="deleteMaterial(material)"
                >
                  Удалить
                </button>
              </div>
            </article>
          </div>


        </section>

        <section v-if="isManager" v-show="screen === 'ai'" class="admin-section">
          <div class="section-heading">
            <span class="section-number">05</span>
            <div>
              <p class="section-kicker">Модели и промпты</p>
              <h2>Искусственный интеллект</h2>
            </div>
          </div>

          <p class="muted">
            Выбор модели сохраняется на сервере сразу и применяется к генерации вопросов
            и проверке ответов студентов. API-ключ хранится только на сервере.
          </p>

          <p v-if="!adminAi.models?.length" class="muted">
            Модели ещё не заполнены на сервере.
          </p>

          <div class="field-grid">
            <label>
              Генерация вопросов
              <select
                :value="aiGenerationModel?.code || ''"
                :disabled="busy || aiModelsLoading || !adminAi.models?.length"
                @change="saveAiModel('generation', $event)"
              >
                <option
                  v-for="model in adminAi.models"
                  :key="model.code"
                  :value="model.code"
                >
                  {{ model.displayName || model.code }}
                </option>
              </select>
              <small class="muted">
                Создаёт вопросы по прикреплённым материалам аттестации.
              </small>
              <small v-if="aiModelDescription(aiGenerationModel)" class="muted">
                {{ aiModelDescription(aiGenerationModel) }}
              </small>
            </label>

            <label>
              Проверка ответов
              <select
                :value="aiEvaluationModel?.code || ''"
                :disabled="busy || aiModelsLoading || !adminAi.models?.length"
                @change="saveAiModel('evaluation', $event)"
              >
                <option
                  v-for="model in adminAi.models"
                  :key="model.code"
                  :value="model.code"
                >
                  {{ model.displayName || model.code }}
                </option>
              </select>
              <small class="muted">
                Проверяет ответы сотрудника после завершения аттестации.
              </small>
              <small v-if="aiModelDescription(aiEvaluationModel)" class="muted">
                {{ aiModelDescription(aiEvaluationModel) }}
              </small>
            </label>
          </div>

          <div class="button-row">
            <button
              type="button"
              class="secondary-button"
              :disabled="aiModelsLoading || busy"
              @click="refreshAiModels"
            >
              {{ aiModelsLoading ? 'Загружаем список…' : 'Обновить список' }}
            </button>
          </div>

          <p v-if="aiModelsLoading" class="muted" role="status">
            Загружаем модели с сервера…
          </p>

          <p v-if="aiStatus" class="message" role="status">{{ aiStatus }}</p>
          <p v-if="aiError" class="error" role="alert">{{ aiError }}</p>

          <div class="ai-hint">
            <p class="ai-hint__title">Как это работает</p>
            <p>
              Модель работает в облаке за сервером: генерацию вопросов и проверку ответов
              выполняет ai-agent. API-ключ хранится только на сервере и в браузер не передаётся.
              Здесь показаны модели, которые применяет сервер.
            </p>
          </div>

          <label>
            Промпт
            <select
              :value="aiForm.promptCode"
              @change="selectPrompt($event.target.value)"
            >
              <option
                v-for="prompt in adminAi.prompts"
                :key="prompt.code"
                :value="prompt.code"
              >
                {{ prompt.title }} (v{{ prompt.version }})
              </option>
            </select>
          </label>

          <label>
            Текст промпта
            <textarea v-model="aiForm.promptBody" rows="8" maxlength="200000" />
          </label>

          <div class="button-row">
            <button
              :disabled="busy || aiModelsLoading || !aiForm.promptBody.trim()"
              type="button"
              @click="savePrompt"
            >
              {{ busy ? 'Сохраняем…' : 'Сохранить новую версию' }}
            </button>
          </div>
        </section>

        <div class="dashboard">
          <section v-show="screen === 'home' && !exam.visible" class="dashboard-section">
            <div class="section-heading">
              <span class="section-number">{{ sectionNo.catalog }}</span>
              <div>
                <p class="section-kicker">Учебный каталог</p>
                <h2>Доступные {{ labels.catalog.toLowerCase() }}</h2>
              </div>
            </div>

            <p v-if="subjects.length === 0" class="muted">
              Активных {{ labels.catalog.toLowerCase() }} пока нет.
            </p>

            <article
              v-for="subject in subjects"
              :key="subject.id"
              class="item subject-card"
            >
              <div>
                <h3>{{ subject.name }}</h3>
                <p v-if="chosenStudentAssessment(subject)?.description || subject.description">
                  {{ chosenStudentAssessment(subject)?.description || subject.description }}
                </p>
                <label v-if="publishedAssessments(subject).length > 1" class="subject-assessment-select">
                  Тест
                  <select v-model="assessmentChoices[subject.id]">
                    <option
                      v-for="assessment in publishedAssessments(subject)"
                      :key="assessment.id"
                      :value="assessment.id"
                    >
                      {{ assessment.name }}
                    </option>
                  </select>
                </label>
                <p v-if="chosenStudentAssessment(subject)?.maxAttempts || subject.max_attempts" class="muted">
                  Максимум попыток: {{ chosenStudentAssessment(subject)?.maxAttempts || subject.max_attempts }}
                </p>
                <p v-if="chosenStudentAssessment(subject)?.availableFrom || subject.available_from" class="subject-meta">
                  <span class="chip chip--muted">
                    доступ с {{ formatDate(chosenStudentAssessment(subject)?.availableFrom || subject.available_from) }}
                  </span>
                </p>
                <p class="subject-meta">
                  <span
                    v-if="disciplineBest(subject.id, chosenStudentAssessment(subject)?.id) !== null"
                    class="chip chip--accent"
                  >
                    лучший {{ disciplineBest(subject.id, chosenStudentAssessment(subject)?.id) }}%
                  </span>
                  <span class="chip chip--muted">
                    попыток: {{ subjectAttemptsCount(subject.id, chosenStudentAssessment(subject)?.id) }}
                  </span>
                  <span v-if="chosenStudentAssessment(subject)?.availableUntil || subject.available_until" class="chip chip--muted">
                    до {{ formatDate(chosenStudentAssessment(subject)?.availableUntil || subject.available_until) }}
                  </span>
                </p>
              </div>
              <div class="subject-actions">
                <button
                  type="button"
                  class="secondary-button"
                  @click="openDiscipline(subject, chosenStudentAssessment(subject))"
                >
                  Подробнее
                </button>
                <button
                  type="button"
                  :disabled="busy"
                  @click="startExam(subject, chosenStudentAssessment(subject))"
                >
                  {{
                    busy
                      ? 'Подождите…'
                      : activeAttemptFor(subject.id, chosenStudentAssessment(subject)?.id)
                        ? `Продолжить ${labels.examAccusative}`
                        : labels.examAction
                  }}
                </button>
              </div>
            </article>
          </section>

          <!-- Статистика: admin/teacher, компактные KPI и две таблицы. -->
          <section v-if="isManager" v-show="screen === 'results' && !exam.visible" class="stats-section">
            <div class="section-heading">
              <span class="section-number">{{ sectionNo.stats }}</span>
              <div>
                <p class="section-kicker">Сводка</p>
                <h2>Статистика по {{ labels.subjectsDative }}</h2>
              </div>
            </div>

            <div class="filter-bar">
              <label>
                {{ labels.subject }}
                <select v-model="statsFilters.subject_id">
                  <option value="">Все</option>
                  <option
                    v-for="subject in adminSubjects"
                    :key="subject.id"
                    :value="subject.id"
                  >
                    {{ subject.name }}
                  </option>
                </select>
              </label>

              <label>
                Направление
                <select v-model="statsFilters.direction_id">
                  <option value="">Все</option>
                  <option
                    v-for="direction in directions"
                    :key="direction.id"
                    :value="direction.id"
                  >
                    {{ direction.name }}
                  </option>
                </select>
              </label>

              <label>
                С даты
                <input v-model="statsFilters.from" type="date">
              </label>

              <label>
                По дату
                <input v-model="statsFilters.to" type="date">
              </label>

              <div class="filter-actions">
                <button type="button" :disabled="stats.loading" @click="loadStats({ manual: true })">
                  {{ stats.loading ? 'Считаем…' : 'Показать' }}
                </button>
                <button class="secondary-button" type="button" @click="resetStatsFilters">
                  Сбросить
                </button>
              </div>
            </div>

            <p v-if="stats.error" class="inline-error">{{ stats.error }}</p>

            <div v-else-if="stats.loading && !stats.ready" class="stats-skeleton" aria-live="polite">
              <span class="skeleton" />
              <span class="skeleton" />
              <span class="skeleton" />
              <span class="skeleton" />
            </div>

            <template v-else-if="stats.ready">
              <div class="kpi-grid">
                <article class="kpi-card">
                  <p class="kpi-label">Попыток</p>
                  <strong class="kpi-value">{{ stats.data.totals.attempts }}</strong>
                  <p class="kpi-hint">за выбранный период</p>
                </article>
                <article class="kpi-card">
                  <p class="kpi-label">{{ labels.participants }}</p>
                  <strong class="kpi-value">{{ stats.data.totals.students }}</strong>
                  <p class="kpi-hint">уникальных участников</p>
                </article>
                <article class="kpi-card kpi-card--accent">
                  <p class="kpi-label">Средний результат</p>
                  <strong class="kpi-value">{{ formatPercent(stats.data.totals.averagePercent) }}</strong>
                  <p class="kpi-hint">по завершённым попыткам</p>
                </article>
                <article class="kpi-card" :class="{ 'kpi-card--warning': stats.data.totals.needsReview > 0 }">
                  <p class="kpi-label">Требуют проверки</p>
                  <strong class="kpi-value">{{ stats.data.totals.needsReview }}</strong>
                  <p class="kpi-hint">ответов ждут преподавателя</p>
                </article>
              </div>

              <div class="stats-panels">
                <article class="stats-card">
                  <h3>Распределение оценок</h3>
                  <ul class="grade-bars">
                    <li v-for="row in statsGradeRows" :key="row.grade" class="grade-row">
                      <span class="grade-row-label">{{ row.label }}</span>
                      <span class="grade-track">
                        <span class="grade-fill" :style="{ width: `${row.width}%` }" />
                      </span>
                      <span class="grade-count">{{ row.count }}</span>
                    </li>
                  </ul>
                </article>

                <article class="stats-card">
                  <h3>По {{ labels.subjectsDative }}</h3>
                  <p v-if="stats.data.subjects.length === 0" class="muted">
                    Нет данных за выбранный период.
                  </p>
                  <div v-else class="table-scroll">
                    <table class="stats-table">
                      <thead>
                        <tr>
                          <th>{{ labels.subject }}</th>
                          <th>Попыток</th>
                          <th>{{ labels.participants }}</th>
                          <th>Средний</th>
                        </tr>
                      </thead>
                      <tbody>
                        <tr v-for="subject in stats.data.subjects" :key="subject.id || subject.title">
                          <td>{{ subject.title }}</td>
                          <td>{{ subject.attempts }}</td>
                          <td>{{ subject.students }}</td>
                          <td>{{ formatPercent(subject.averagePercent) }}</td>
                        </tr>
                      </tbody>
                    </table>
                  </div>
                </article>
              </div>

              <article class="stats-card">
                <h3>По направлениям</h3>
                <p v-if="stats.data.directions.length === 0" class="muted">
                  Нет данных за выбранный период.
                </p>
                <div v-else class="table-scroll">
                  <table class="stats-table">
                    <thead>
                      <tr>
                        <th>Направление</th>
                        <th>Попыток</th>
                        <th>Студентов</th>
                        <th>Средний</th>
                      </tr>
                    </thead>
                    <tbody>
                      <tr v-for="direction in stats.data.directions" :key="direction.id || direction.title">
                        <td>{{ direction.title }}</td>
                        <td>{{ direction.attempts }}</td>
                        <td>{{ direction.students }}</td>
                        <td>{{ formatPercent(direction.averagePercent) }}</td>
                      </tr>
                    </tbody>
                  </table>
                </div>
              </article>

              <article class="stats-card">
                <h3>По студентам</h3>
                <p v-if="stats.data.students.length === 0" class="muted">
                  Нет данных за выбранный период.
                </p>
                <div v-else class="table-scroll">
                  <table class="stats-table">
                    <thead>
                      <tr>
                        <th>ФИО</th>
                        <th>Попыток</th>
                        <th>Средний</th>
                        <th>Лучший</th>
                        <th>Последняя попытка</th>
                      </tr>
                    </thead>
                    <tbody>
                      <tr v-for="student in stats.data.students" :key="student.id || student.fullName">
                        <td>{{ student.fullName }}</td>
                        <td>{{ student.attempts }}</td>
                        <td>{{ formatPercent(student.averagePercent) }}</td>
                        <td>{{ formatPercent(student.bestPercent) }}</td>
                        <td>{{ formatDate(student.lastAttemptAt) }}</td>
                      </tr>
                    </tbody>
                  </table>
                </div>
              </article>
            </template>
          </section>

          <section v-show="screen === 'results' && !exam.visible" class="dashboard-section">
            <div class="section-heading">
              <span class="section-number">{{ sectionNo.attempts }}</span>
              <div>
                <p class="section-kicker">История</p>
                <h2>{{ isManager ? 'Все попытки' : 'Мои попытки' }}</h2>
              </div>
            </div>

            <div class="filter-bar">
              <label>
                {{ labels.subject }}
                <select v-model="attemptFilters.subject_id">
                  <option value="">Все</option>
                  <option
                    v-for="subject in filterSubjects"
                    :key="subject.id"
                    :value="subject.id"
                  >
                    {{ subject.name }}
                  </option>
                </select>
              </label>

              <label>
                Статус
                <select v-model="attemptFilters.status">
                  <option value="">Все</option>
                  <option
                    v-for="option in attemptStatusOptions"
                    :key="option.value"
                    :value="option.value"
                  >
                    {{ option.label }}
                  </option>
                </select>
              </label>

              <label v-if="isManager">
                {{ labels.participant }}
                <select v-model="attemptFilters.user_id">
                  <option value="">Все</option>
                  <option
                    v-for="account in filterStudents"
                    :key="account.id"
                    :value="account.id"
                  >
                    {{ account.name }}
                  </option>
                </select>
              </label>

              <label>
                С даты
                <input v-model="attemptFilters.from" type="date">
              </label>

              <label>
                По дату
                <input v-model="attemptFilters.to" type="date">
              </label>

              <div class="filter-actions">
                <button type="button" :disabled="attemptsLoading" @click="loadAttempts()">
                  {{ attemptsLoading ? 'Загружаем…' : 'Показать' }}
                </button>
                <button class="secondary-button" type="button" @click="resetAttemptFilters">
                  Сбросить
                </button>
              </div>
            </div>

            <p v-if="attemptsError" class="inline-error">{{ attemptsError }}</p>

            <p v-if="attemptsLoading && attempts.length === 0" class="muted">
              Загружаем попытки…
            </p>
            <p v-else-if="attempts.length === 0" class="muted">
              Попыток пока нет. Начните {{ labels.examAccusative }} в каталоге.
            </p>

            <ul v-else class="attempt-list">
              <li v-for="attempt in attempts" :key="attempt.id">
                <button
                  type="button"
                  class="attempt-card"
                  :class="{ selected: exam.attemptId === attempt.id }"
                  :disabled="exam.loading"
                  @click="openAttempt(attempt)"
                >
                  <span class="attempt-main">
                    <strong>{{ attempt.subject?.name || attempt.subjectTitle || labels.subject }}</strong>
                    <span
                      v-if="attempt.assessmentName || attempt.assessmentTitle || attempt.assessment_name"
                      class="attempt-assessment"
                    >
                      {{ attempt.assessmentName || attempt.assessmentTitle || attempt.assessment_name }}
                    </span>
                    <span v-if="isManager && attempt.user" class="muted">
                      {{ attempt.user.name }} · {{ attempt.user.email }}
                    </span>
                    <span v-else-if="attempt.userName" class="muted">
                      {{ attempt.userName }}
                    </span>
                    <small class="muted">{{ formatDate(attempt.started_at || attempt.startedAt) }}</small>
                  </span>

                  <span class="attempt-meta">
                    <span class="status-chip" :class="statusClass(attempt.status)">
                      {{ attemptStatusLabel(attempt.status) }}
                    </span>
                    <span v-if="attemptPercent(attempt) !== null" class="attempt-percent">
                      {{ attemptPercent(attempt) }}%
                    </span>
                    <span v-if="attemptGrade(attempt)" class="grade-pill">
                      {{ attemptGrade(attempt) }}
                    </span>
                    <span v-if="attempt.needs_review" class="status-chip status-chip--review">
                      на проверке
                    </span>
                    <span v-if="attempt.questions_count" class="attempt-questions">
                      {{ attempt.questions_count }} {{ pluralRu(attempt.questions_count, ['вопрос', 'вопроса', 'вопросов']) }}
                    </span>
                    <span class="attempt-open">
                      {{ attempt.status === 'in_progress' && user.role === 'user' ? 'Продолжить' : 'Журнал' }}
                    </span>
                  </span>
                </button>
              </li>
            </ul>

            <p v-if="attempts.length" class="attempt-total muted">
              Показано {{ attempts.length }} из {{ attemptsMeta.total }}
              <template v-if="attemptsMeta.lastPage > 1">
                · страница {{ attemptsMeta.currentPage }} из {{ attemptsMeta.lastPage }}
              </template>
            </p>

            <div v-if="attemptsMeta.lastPage > 1" class="pagination">
              <button
                type="button"
                class="secondary-button"
                :disabled="attemptsMeta.currentPage <= 1 || attemptsLoading"
                @click="goAttemptsPage(attemptsMeta.currentPage - 1)"
              >
                ← Назад
              </button>
              <span class="muted">Страница {{ attemptsMeta.currentPage }} из {{ attemptsMeta.lastPage }}</span>
              <button
                type="button"
                class="secondary-button"
                :disabled="attemptsMeta.currentPage >= attemptsMeta.lastPage || attemptsLoading"
                @click="goAttemptsPage(attemptsMeta.currentPage + 1)"
              >
                Вперёд →
              </button>
            </div>
          </section>
        </div>

        <section v-show="screen === 'discipline' && !exam.visible" class="screen screen--discipline">
          <div class="screen-head">
            <button type="button" class="ghost-button" @click="goScreen('home')">← Каталог</button>
          </div>

          <template v-if="discipline">
            <header class="discipline-hero">
              <div>
                <p class="section-kicker">Дисциплина</p>
                <h2>{{ discipline.name }}</h2>
                <p
                  v-if="selectedDisciplineAssessment()?.description || discipline.description"
                  class="muted"
                >
                  {{ selectedDisciplineAssessment()?.description || discipline.description }}
                </p>
                <label v-if="disciplineAssessments.length > 1" class="discipline-assessment-select">
                  Тест
                  <select
                    :value="disciplineAssessmentId"
                    @change="selectDisciplineAssessment($event.target.value)"
                  >
                    <option
                      v-for="assessment in disciplineAssessments"
                      :key="assessment.id"
                      :value="assessment.id"
                    >
                      {{ assessment.name }}
                    </option>
                  </select>
                </label>
              </div>
              <div class="discipline-hero__side">
                <p v-if="disciplineBest(discipline.id, disciplineAssessmentId) !== null" class="discipline-score">
                  {{ disciplineBest(discipline.id, disciplineAssessmentId) }}%
                  <small>лучший результат</small>
                </p>
                <button
                  type="button"
                  :disabled="busy"
                  @click="startExam(discipline, selectedDisciplineAssessment())"
                >
                  {{
                    activeAttemptFor(discipline.id, disciplineAssessmentId)
                      ? `Продолжить ${labels.examAccusative}`
                      : labels.examAction
                  }}
                </button>
              </div>
            </header>

            <div class="discipline-grid">
              <article class="panel">
                <h3>Материалы для подготовки</h3>
                <p v-if="materialsMeta.chunks" class="muted">Фрагментов материала: {{ materialsMeta.chunks }}</p>
                <p v-if="disciplineLoading" class="muted">Загружаем список…</p>
                <p v-else-if="disciplineMaterials.length === 0" class="muted">
                  Преподаватель ещё не загрузил материалы по этой дисциплине.
                </p>
                <ul v-else class="material-list">
                  <li v-for="material in disciplineMaterials" :key="material.id" class="material-row">
                    <div>
                      <strong>{{ material.originalName }}</strong>
                      <p class="muted">
                        {{ material.mimeType || 'файл' }} · {{ Math.max(1, Math.round((material.sizeBytes || 0) / 1024)) }} КБ
                      </p>
                    </div>
                    <a
                      v-if="material.downloadUrl"
                      class="secondary-button"
                      :href="material.downloadUrl"
                      target="_blank"
                      rel="noopener"
                    >
                      Скачать
                    </a>
                  </li>
                </ul>
              </article>

              <article class="panel">
                <h3>Мои попытки</h3>
                <p v-if="disciplineHistory(discipline.id, disciplineAssessmentId).length === 0" class="muted">
                  По этой дисциплине попыток ещё не было.
                </p>
                <ul v-else class="attempt-history">
                  <li v-for="attempt in disciplineHistory(discipline.id, disciplineAssessmentId)" :key="attempt.id">
                    <div>
                      <strong>{{ formatDate(attempt.started_at) }}</strong>
                      <p class="muted">{{ attempt.status === 'in_progress' ? 'Не завершена' : `${attempt.percent ?? 0}%` }}</p>
                    </div>
                    <span v-if="attempt.grade_code" class="chip">{{ attempt.grade_code }}</span>
                  </li>
                </ul>
              </article>
            </div>
          </template>
        </section>

        <section v-show="screen === 'profile' && !exam.visible" class="screen screen--profile">
          <div class="profile-card">
            <div class="profile-avatar" aria-hidden="true">{{ profileInitials }}</div>
            <div>
              <p class="section-kicker">Личный кабинет</p>
              <h2>{{ profile?.fullName || user.name }}</h2>
              <p class="muted">
                {{ roleLabel(user.role) }}
                <template v-if="profile?.direction"> · {{ profile.direction.title || profile.direction.name }}</template>
              </p>
              <p class="muted">{{ user.email }}</p>
            </div>
          </div>

          <div class="kpi-grid">
            <article class="kpi-card">
              <strong>{{ profileStats.total }}</strong>
              <span>Попыток</span>
            </article>
            <article class="kpi-card">
              <strong>{{ profileStats.passed }}</strong>
              <span>Сдано</span>
            </article>
            <article class="kpi-card kpi-card--accent">
              <strong>{{ profileStats.average }}%</strong>
              <span>Средний балл</span>
            </article>
          </div>

          <form class="panel" @submit.prevent="saveProfile">
            <h3>Личные данные</h3>
            <p class="muted">Имя и направление видны преподавателю в результатах и статистике.</p>

            <div class="field-grid">
              <label>
                ФИО
                <input v-model="profileName" type="text" maxlength="300" autocomplete="name">
              </label>
              <label>
                Направление
                <select v-model="profileDirection">
                  <option value="">Не указано</option>
                  <option v-for="direction in directions" :key="direction.id" :value="direction.id">
                    {{ direction.name }}
                  </option>
                </select>
              </label>
            </div>

            <button type="submit" :disabled="profileSaving || !profileName.trim()">
              {{ profileSaving ? 'Сохраняем…' : 'Сохранить профиль' }}
            </button>
          </form>

          <form class="panel" @submit.prevent="changeOwnPassword">
            <h3>Смена пароля</h3>
            <p class="muted">После смены остальные сеансы завершатся, текущий останется.</p>

            <div class="field-grid">
              <label>
                Текущий пароль
                <input v-model="passwordForm.current_password" type="password" autocomplete="current-password">
              </label>
              <label>
                Новый пароль
                <input v-model="passwordForm.password" type="password" minlength="8" autocomplete="new-password">
              </label>
              <label>
                Повторите пароль
                <input v-model="passwordForm.password_confirmation" type="password" minlength="8" autocomplete="new-password">
              </label>
            </div>

            <button
              type="submit"
              :disabled="passwordSaving || !passwordForm.current_password || passwordForm.password.length < 8"
            >
              {{ passwordSaving ? 'Меняем…' : 'Сменить пароль' }}
            </button>
          </form>

          <div class="panel panel--danger">
            <h3>Удаление аккаунта</h3>
            <p class="muted">
              Аккаунт будет помечен на удаление, данные хранятся 30 дней. Восстановить вход можно только
              обращением к администратору.
            </p>
            <p v-if="profile?.isProtected" class="muted">Защищённую учётную запись удалить нельзя.</p>

            <template v-else>
              <button
                v-if="!deleteAccountArmed"
                type="button"
                class="danger-button"
                @click="deleteAccountArmed = true"
              >
                Удалить аккаунт
              </button>
              <div v-else class="button-row">
                <button type="button" class="danger-button" :disabled="deleteAccountBusy" @click="deleteOwnAccount">
                  {{ deleteAccountBusy ? 'Удаляем…' : 'Подтвердить удаление' }}
                </button>
                <button type="button" class="secondary-button" @click="deleteAccountArmed = false">Отмена</button>
              </div>
            </template>
          </div>
        </section>

        <p v-if="message" class="message" role="status">{{ message }}</p>
        <p v-if="errorMessage" class="error" role="alert">{{ errorMessage }}</p>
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
              <span class="password-field">
                <input
                  v-model="loginForm.password"
                  :type="loginPasswordVisible ? 'text' : 'password'"
                  autocomplete="current-password"
                  required
                >
                <button
                  type="button"
                  class="icon-button password-toggle"
                  :aria-label="loginPasswordVisible ? 'Скрыть пароль' : 'Показать пароль'"
                  @click="loginPasswordVisible = !loginPasswordVisible"
                >
                  {{ loginPasswordVisible ? 'Скрыть' : 'Показать' }}
                </button>
              </span>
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
              ФИО
              <input
                v-model.trim="registrationForm.name"
                type="text"
                autocomplete="name"
                minlength="3"
                :disabled="codeRequested"
                required
              >
            </label>
            <label>
              Электронная почта
              <input
                v-model.trim="registrationForm.email"
                type="email"
                autocomplete="email"
                :disabled="codeRequested"
                required
              >
            </label>

            <label>
              Направление
              <select v-model="registrationForm.direction_id" :disabled="codeRequested">
                <option value="">Не задано</option>
                <option
                  v-for="direction in directions"
                  :key="direction.id"
                  :value="direction.id"
                >
                  {{ direction.name }}
                </option>
              </select>
              <small class="muted">
                Список направлений приходит с сервера; при выборе сохраняется в профиле.
              </small>
            </label>

            <label v-if="!codeRequested" class="checkbox-label">
              <input v-model="registrationForm.consent" type="checkbox">
              Согласен на обработку персональных данных
            </label>

            <button
              v-if="!codeRequested"
              :disabled="busy || !registrationForm.consent"
              type="button"
              @click="requestRegistrationCode"
            >
              {{ busy ? 'Отправляем…' : 'Получить код' }}
            </button>

            <template v-if="codeRequested">
              <p class="auth-hint">
                Код отправлен на {{ registrationForm.email }}. Введите шесть цифр из письма.
              </p>
              <p v-if="registrationDebugCode" class="inline-note">
                Почта не подключена: демо-код <strong>{{ registrationDebugCode }}</strong>
              </p>
              <label>
                Код из письма
                <input
                  v-model.trim="registrationForm.code"
                  inputmode="numeric"
                  autocomplete="one-time-code"
                  maxlength="6"
                  minlength="6"
                  pattern="[0-9]{6}"
                  title="Шесть цифр из письма"
                  @input="normalizeRegistrationCode"
                  required
                >
              </label>
              <label>
                Пароль
                <span class="password-field">
                  <input
                    v-model="registrationForm.password"
                    :type="registrationPasswordVisible ? 'text' : 'password'"
                    autocomplete="new-password"
                    minlength="8"
                    required
                  >
                  <button
                    type="button"
                    class="icon-button password-toggle"
                    :aria-label="registrationPasswordVisible ? 'Скрыть пароль' : 'Показать пароль'"
                    @click="registrationPasswordVisible = !registrationPasswordVisible"
                  >
                    {{ registrationPasswordVisible ? 'Скрыть' : 'Показать' }}
                  </button>
                </span>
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
              <div class="button-row">
                <button :disabled="busy" type="submit">
                  {{ busy ? 'Создаём аккаунт…' : 'Подтвердить почту и зарегистрироваться' }}
                </button>
                <button
                  type="button"
                  class="secondary-button"
                  :disabled="busy"
                  @click="resendRegistrationCode"
                >
                  Отправить код ещё раз
                </button>
              </div>
              <button
                type="button"
                class="link-button"
                :disabled="busy"
                @click="editRegistrationData"
              >
                Изменить данные
              </button>
            </template>
          </form>
        </section>
      </template>

      <p v-if="!user && message" class="message" role="status">{{ message }}</p>
      <p v-if="!user && errorMessage" class="error" role="alert">{{ errorMessage }}</p>

      <footer class="page-footer">
        <span>{{ brand.title }}</span>
        <span>{{ brand.subtitle }}</span>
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
  font-family: Roboto, "Segoe UI", system-ui, -apple-system, Arial, sans-serif;
  color: #212121;
  background: #f5f5f5;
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
    border-color 150ms ease,
    box-shadow 150ms ease,
    opacity 150ms ease;
}

button:not(:disabled):hover {
  transform: translateY(-1px);
}

button:disabled {
  opacity: 0.58;
  cursor: not-allowed;
}

:focus-visible {
  outline: 2px solid var(--accent);
  outline-offset: 2px;
}

.page {
  --page-bg: #f5f5f5;
  --surface: #ffffff;
  --surface-soft: #f7f9fb;
  --surface-accent: #e3f2fd;
  --text: #212121;
  --muted: #757575;
  --border: #e0e0e0;
  --primary: #1565c0;
  --primary-hover: #0d47a1;
  --accent: #1565c0;
  --accent-soft: #e3f2fd;
  --danger: #b00020;
  --warning: #ef6c00;
  --success: #2e7d32;
  --shadow: 0 1px 2px rgb(0 0 0 / 6%), 0 8px 24px rgb(0 0 0 / 5%);

  min-height: 100vh;
  min-height: 100dvh;
  display: block;
  padding: 24px 18px 48px;
  color: var(--text);
  background: var(--page-bg);
}

/* РИТГ: более светлая, воздушная подача с голубыми градиентами. */
.page.theme-ritg {
  --page-bg: #f2f2f7;
  --surface: #ffffff;
  --surface-soft: #f7f7fa;
  --surface-accent: #e6f4fc;
  --text: #1c1c1e;
  --muted: #6c6c70;
  --border: #e5e5ea;
  --primary: #1495e0;
  --primary-hover: #0b6fa8;
  --accent: #1495e0;
  --accent-soft: #e6f4fc;
  --danger: #ff3b30;
  --warning: #ff9500;
  --success: #34c759;
  --shadow: 0 1px 2px rgb(28 41 54 / 5%), 0 10px 26px rgb(28 41 54 / 7%);
}

/* ВТ: та же светлая гамма, но более строгие тёмно-синие акценты. */
.page.theme-vt {
  --page-bg: #f5f5f5;
  --surface: #ffffff;
  --surface-soft: #f7f9fb;
  --surface-accent: #e3f2fd;
  --text: #212121;
  --muted: #757575;
  --border: #e0e0e0;
  --primary: #1565c0;
  --primary-hover: #0d47a1;
  --accent: #1565c0;
  --accent-soft: #e3f2fd;
  --danger: #b00020;
  --warning: #ef6c00;
  --success: #4caf50;
  --shadow: 0 1px 2px rgb(0 0 0 / 6%), 0 8px 24px rgb(0 0 0 / 5%);
}

.card {
  --card-pad-x: 28px;

  position: relative;
  width: min(100%, 1240px);
  min-width: 0;
  margin: 0 auto;
  padding: 0 var(--card-pad-x) 32px;
  overflow: visible;
  border: 1px solid var(--border);
  border-radius: 18px;
  background: var(--surface);
  box-shadow: var(--shadow);
}

.brand-header {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 24px;
  padding: 24px 0 18px;
  border-bottom: 1px solid var(--border);
}

/* Верхняя навигация в духе Android: иконка + подпись, активный пункт — синий. */
.app-nav {
  position: sticky;
  max-width: none;
  top: 0;
  z-index: 20;
  display: flex;
  gap: 6px;
  margin: 0 calc(var(--card-pad-x) * -1);
  padding: 10px var(--card-pad-x);
  padding-left: max(var(--card-pad-x), env(safe-area-inset-left));
  padding-right: max(var(--card-pad-x), env(safe-area-inset-right));
  overflow-x: auto;
  overscroll-behavior-x: contain;
  border-bottom: 1px solid var(--border);
  background: color-mix(in srgb, var(--surface) 92%, transparent);
  backdrop-filter: blur(10px);
  scrollbar-width: thin;
  scroll-padding-inline: var(--card-pad-x);
  -webkit-overflow-scrolling: touch;
}

.app-nav__item {
  display: inline-flex;
  flex: 0 0 auto;
  align-items: center;
  gap: 8px;
  padding: 9px 16px;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: var(--muted);
  font: inherit;
  font-size: 14px;
  font-weight: 600;
  white-space: nowrap;
  cursor: pointer;
  transition: background 0.15s ease, color 0.15s ease;
}

.app-nav__item:hover {
  background: var(--surface-soft);
  color: var(--text);
}

.app-nav__item.active {
  background: var(--accent-soft);
  color: var(--primary);
}

.app-nav__icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 20px;
  height: 20px;
  font-size: 15px;
}

.screen {
  display: grid;
  gap: 18px;
  padding-top: 20px;
}

.screen--profile {
  max-width: 900px;
}

.profile-card {
  display: flex;
  align-items: center;
  gap: 20px;
  padding: 22px;
  border: 1px solid var(--border);
  border-radius: 16px;
  background: var(--surface-soft);
}

.profile-avatar {
  display: grid;
  flex: 0 0 auto;
  place-items: center;
  width: 68px;
  height: 68px;
  border-radius: 50%;
  background: var(--primary);
  color: #fff;
  font-size: 24px;
  font-weight: 700;
  letter-spacing: 0.5px;
}

.profile-card h2 {
  margin: 2px 0 4px;
}

.panel {
  padding: 22px;
  border: 1px solid var(--border);
  border-radius: 16px;
  background: var(--surface);
}

.panel h3 {
  margin: 0 0 6px;
  font-size: 18px;
}

.panel .muted {
  margin: 0 0 16px;
}

.panel--danger {
  border-color: color-mix(in srgb, var(--danger) 35%, var(--border));
  background: color-mix(in srgb, var(--danger) 4%, var(--surface));
}

.button-row {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.subject-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin: 10px 0 0;
}

.subject-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  justify-content: flex-end;
}

.screen-head {
  display: flex;
  align-items: center;
  gap: 10px;
}

.screen-head .ghost-button {
  padding: 8px 14px;
}

.discipline-hero {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 24px;
  padding: 24px;
  border: 1px solid var(--border);
  border-radius: 16px;
  background: linear-gradient(135deg, var(--surface-accent), var(--surface));
}

.discipline-hero h2 {
  margin: 4px 0 8px;
  font-size: clamp(24px, 2.4vw, 32px);
}

.discipline-hero__side {
  display: grid;
  flex: 0 0 auto;
  gap: 12px;
  justify-items: end;
}

.discipline-score {
  margin: 0;
  color: var(--primary);
  font-size: 34px;
  font-weight: 700;
  line-height: 1;
}

.discipline-score small {
  display: block;
  margin-top: 6px;
  color: var(--muted);
  font-size: 12px;
  font-weight: 500;
}

.discipline-grid {
  display: grid;
  gap: 18px;
  grid-template-columns: minmax(0, 1.4fr) minmax(0, 1fr);
}

.subject-assessment-select,
.discipline-assessment-select {
  display: grid;
  gap: 6px;
  width: min(100%, 360px);
  margin: 10px 0 0;
  color: var(--muted);
  font-size: 13px;
}

.subject-assessment-select select,
.discipline-assessment-select select {
  width: 100%;
}

.assessment-block {
  margin-top: 16px;
  padding-top: 14px;
  border-top: 1px dashed var(--border);
}

.assessment-block__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 10px;
}

.assessment-block__head h4 {
  margin: 0;
  font-size: 15px;
}

.assessment-list {
  display: grid;
  gap: 10px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.assessment-card {
  padding: 12px 14px;
  border: 1px solid var(--border);
  border-radius: 12px;
  background: var(--surface-soft);
}

.assessment-card__title {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin: 0 0 4px;
}

.assessment-card .button-row {
  margin-top: 10px;
}

.assessment-chip {
  display: inline-flex;
  align-items: center;
  min-height: 22px;
  padding: 2px 8px;
  border-radius: 999px;
  border: 1px solid var(--border);
  background: var(--surface);
  color: var(--muted);
  font-size: 11px;
  font-weight: 600;
  white-space: nowrap;
}

.assessment-chip--default {
  border-color: color-mix(in srgb, var(--primary) 40%, var(--border));
  color: var(--primary);
}

.attempt-assessment {
  display: block;
  color: var(--muted);
  font-size: 12px;
}

.exam-assessment-name {
  margin: 2px 0 8px;
  color: var(--muted);
  font-size: 14px;
  font-weight: 600;
}

.material-list,
.attempt-history {
  display: grid;
  gap: 10px;
  margin: 14px 0 0;
  padding: 0;
  list-style: none;
}

.material-row,
.attempt-history li {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding: 12px 14px;
  border: 1px solid var(--border);
  border-radius: 12px;
  background: var(--surface-soft);
}

.material-row strong {
  display: block;
  overflow-wrap: anywhere;
}

.material-row button {
  min-height: 44px;
}

button.icon-button,
button.nav-cell,
button.log-toggle,
.attempt-card {
  min-height: 0;
}

.secondary-button {
  text-decoration: none;
  white-space: nowrap;
}

.search-field {
  display: grid;
  gap: 6px;
  max-width: 420px;
  margin: 0 0 14px;
  font-size: 14px;
}

.home-kpi {
  margin: 0 0 16px;
}

.section-actions {
  display: flex;
  justify-content: flex-end;
  margin: 6px 0 14px;
}

.section-actions--center {
  justify-content: center;
}

.modal-backdrop {
  position: fixed;
  inset: 0;
  z-index: 60;
  display: grid;
  place-items: center;
  padding: 20px;
  background: rgb(0 0 0 / 45%);
  overscroll-behavior: contain;
}

.modal {
  width: min(100%, 620px);
  max-width: 100%;
  max-height: 90vh;
  max-height: 90dvh;
  overflow: auto;
  padding: 20px;
  border: 1px solid var(--border);
  border-radius: 18px;
  background: var(--surface);
  box-shadow: 0 24px 60px rgb(0 0 0 / 25%);
}

.modal-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}

.modal-head h3 {
  margin: 0;
  font-size: 20px;
}

.modal-close {
  min-width: 40px;
  min-height: 40px;
  border: 0;
  background: transparent;
  color: var(--muted);
  font-size: 26px;
  line-height: 1;
  cursor: pointer;
}

.question-subject-bar {
  display: flex;
  align-items: flex-end;
  gap: 12px;
  flex-wrap: wrap;
  margin: 8px 0 4px;
  min-width: 0;
}

.question-subject-bar label {
  flex: 1 1 min(260px, 100%);
  min-width: 0;
}

.question-subject-bar select {
  min-width: 0;
  max-width: 100%;
}

.question-subject-bar > button {
  flex: 0 0 auto;
}

.modal--wide {
  width: min(100%, 860px);
  max-width: 100%;
}

.question-manager {
  display: grid;
  gap: 14px;
  min-width: 0;
}

.modal .subject-form {
  margin: 0;
  padding: 0;
  border: 0;
  background: transparent;
}

/* Тёмная тема: включается переключателем в шапке. */
.page.theme-dark {
  --page-bg: #121212;
  --surface: #1e1e1e;
  --surface-soft: #242424;
  --surface-accent: #1a237e;
  --text: #e0e0e0;
  --muted: #9e9e9e;
  --border: #424242;
  --primary: #64b5f6;
  --primary-hover: #42a5f5;
  --accent: #64b5f6;
  --accent-soft: #1a237e;
  --danger: #cf6679;
  --warning: #ffb74d;
  --success: #81c784;
  --shadow: 0 1px 3px rgb(0 0 0 / 45%);
}

.page.theme-dark.theme-ritg {
  --page-bg: #000000;
  --surface: #1c1c1e;
  --surface-soft: #2c2c2e;
  --surface-accent: #0e2f42;
  --text: #ffffff;
  --muted: #8e8e93;
  --border: #38383a;
  --primary: #1495e0;
  --primary-hover: #29b6f6;
  --accent: #4fc3f7;
  --accent-soft: #0e2f42;
  --danger: #ff453a;
  --warning: #ff9f0a;
  --success: #30d158;
}

.page.theme-dark input,
.page.theme-dark textarea,
.page.theme-dark select {
  color: var(--text);
  background: var(--surface);
}

.page.theme-dark .profile-avatar {
  color: #0b1c2c;
}

.page.theme-dark .chip--warning {
  background: color-mix(in srgb, var(--warning) 22%, var(--surface));
}

.theme-toggle {
  min-width: 44px;
  padding: 10px 12px;
  font-size: 18px;
  line-height: 1;
}

@media (max-width: 860px) {
  .discipline-grid {
    grid-template-columns: 1fr;
  }

  .discipline-hero {
    flex-direction: column;
  }

  .discipline-hero__side {
    justify-items: start;
  }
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
  letter-spacing: -0.02em;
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

.header-tools {
  display: flex;
  align-items: center;
  gap: 10px;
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

/* Ручное и автоматическое обновление данных с сервера. */
.welcome-side {
  display: grid;
  justify-items: end;
  gap: 9px;
  text-align: right;
}

.sync-tools {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
}

.sync-hint {
  max-width: 240px;
  color: var(--muted);
  font-size: 11px;
  line-height: 1.35;
}

.sync-hint--error {
  color: var(--danger);
}

.admin-section,
.dashboard {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 19px;
  min-width: 0;
}

.admin-section,
.dashboard-section,
.stats-section {
  margin-top: 18px;
  padding: 20px 22px;
  border: 1px solid var(--border);
  border-radius: 16px;
  background: var(--surface);
}

.admin-section {
  margin-top: 29px;
  padding-top: 25px;
  border-top: 1px solid var(--border);
}

.admin-section > *,
.dashboard-section > *,
.stats-section > * {
  min-width: 0;
}

.section-heading {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
  margin: 3px 0;
  min-width: 0;
}

.section-heading > div {
  min-width: 0;
}

.section-heading h2 {
  margin: 0;
  font-size: 22px;
  letter-spacing: -0.025em;
  overflow-wrap: anywhere;
}

.section-number {
  min-width: 42px;
  height: 42px;
  display: grid;
  flex: 0 0 auto;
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

.role-note {
  margin: 0;
  min-width: 0;
  padding: 12px 14px;
  border: 1px dashed color-mix(in srgb, var(--accent) 55%, var(--border));
  border-radius: 11px;
  color: var(--muted);
  background: var(--surface-soft);
  font-size: 13px;
  line-height: 1.5;
  overflow-wrap: anywhere;
}

.subject-form,
.auth-form,
.material-upload {
  display: grid;
  gap: 14px;
}

.ai-generate {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  align-items: flex-end;
  margin: 12px 0 16px;
  padding: 14px;
  border: 1px solid var(--border);
  border-radius: 14px;
  background: color-mix(in srgb, var(--accent) 7%, transparent);
}

.ai-generate label {
  flex: 1 1 min(240px, 100%);
  min-width: 0;
}

.ai-generate__note {
  flex: 1 1 100%;
  margin: 0;
}

.generation-progress {
  flex: 1 1 100%;
  height: 10px;
  border-radius: 999px;
  background: var(--border);
  overflow: hidden;
}

.generation-progress__bar {
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, var(--primary), var(--accent));
  transition: width 0.4s ease;
}

.ai-generate__warning {
  color: #a26a00;
}

.generation-chip {
  display: inline-flex;
  align-items: center;
  max-width: 100%;
  padding: 4px 10px;
  border-radius: 999px;
  background: var(--accent-soft);
  color: var(--text);
  font-size: 12px;
  overflow-wrap: anywhere;
}

.ai-generate .ghost {
  background: transparent;
  border: 1px solid var(--border);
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

.field-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(220px, 100%), 1fr));
  gap: 14px;
}

label {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 7px;
  min-width: 0;
  color: var(--text);
  font-size: 13px;
  font-weight: 650;
}

input,
textarea,
select {
  width: 100%;
  max-width: 100%;
  min-width: 0;
  min-height: 42px;
  padding: 10px 12px;
  border: 1px solid var(--border);
  border-radius: 8px;
  outline: none;
  color: var(--text);
  background: var(--surface);
  color-scheme: inherit;
}

input:focus,
textarea:focus,
select:focus {
  border-color: var(--accent);
  box-shadow: 0 0 0 3px color-mix(in srgb, var(--accent) 17%, transparent);
}

select:disabled {
  opacity: 0.58;
  cursor: not-allowed;
}

.ai-hint {
  margin-top: 18px;
  min-width: 0;
  padding: 16px;
  border-radius: 16px;
  background: var(--surface-soft);
  background: color-mix(in srgb, var(--primary) 8%, var(--surface));
}

.ai-hint p {
  margin: 0;
  color: var(--muted);
  font-size: 13px;
  line-height: 1.55;
  overflow-wrap: anywhere;
}

.ai-hint .ai-hint__title {
  margin-bottom: 4px;
  color: var(--primary);
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.08em;
  text-transform: uppercase;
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

/* Базовые (primary) кнопки — всё, что не является специальным контролом.
   :where() даёт нулевую специфичность, поэтому обычные классы ниже могут
   переопределять вид без !important. */
button:where(:not(.secondary-button):not(.danger-button):not(.ghost-button):not(.icon-button):not(.link-button):not(.attempt-card):not(.nav-cell):not(.log-toggle)) {
  min-height: 44px;
  padding: 10px 15px;
  border-radius: 8px;
  color: #fff;
  background: var(--primary);
  font-weight: 700;
}

button:where(:not(.secondary-button):not(.danger-button):not(.ghost-button):not(.icon-button):not(.link-button):not(.attempt-card):not(.nav-cell):not(.log-toggle)):not(:disabled):hover {
  background: var(--primary-hover);
  box-shadow: 0 5px 14px color-mix(in srgb, var(--primary) 18%, transparent);
}

.secondary-button,
.danger-button,
.ghost-button,
.icon-button,
.link-button {
  min-height: 44px;
  padding: 10px 15px;
  border-radius: 8px;
  font-weight: 700;
}

.secondary-button {
  color: var(--primary);
  background: var(--surface-accent);
}

.secondary-button:not(:disabled):hover {
  background: var(--accent-soft);
}

.danger-button {
  color: #fff;
  background: var(--danger);
}

.danger-button:not(:disabled):hover {
  background: color-mix(in srgb, var(--danger) 82%, black);
}

.ghost-button {
  min-height: 35px;
  padding: 7px 12px;
  border: 1px solid var(--border);
  color: var(--muted);
  background: transparent;
  font-size: 12px;
}

.ghost-button:not(:disabled):hover {
  border-color: var(--accent);
  color: var(--primary);
}

.icon-button {
  min-height: 34px;
  padding: 6px 11px;
  border: 1px solid color-mix(in srgb, var(--accent) 45%, var(--border));
  color: var(--primary);
  background: var(--surface);
  font-size: 12px;
}

.icon-button[aria-pressed="true"] {
  color: #fff;
  background: var(--primary);
}

.link-button {
  min-height: 0;
  padding: 0;
  color: var(--primary);
  background: transparent;
  font-size: 12px;
  font-weight: 700;
  text-decoration: underline;
}

.password-field {
  position: relative;
  display: block;
}

.password-field input {
  padding-right: 92px;
}

.password-toggle {
  position: absolute;
  top: 5px;
  right: 5px;
  bottom: 5px;
  min-height: 0;
  padding: 0 10px;
}

.password-field .password-toggle:not(:disabled):hover {
  transform: none;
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
  color: var(--muted);
  background: transparent;
  box-shadow: none;
}

.tabs button.active {
  color: #fff;
  background: var(--primary);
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

.item {
  margin: 0;
  padding: 17px;
  border: 1px solid var(--border);
  border-radius: 12px;
  background: var(--surface);
  min-width: 0;
  overflow-wrap: anywhere;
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
  min-width: 0;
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

.user-edit-form {
  display: grid;
  gap: 12px;
  padding: 14px;
  border: 1px solid var(--border);
  border-radius: 11px;
  background: var(--surface-soft);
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

/*
|--------------------------------------------------------------------------
| Экран экзамена
|--------------------------------------------------------------------------
*/
.exam-shell {
  display: grid;
  gap: 16px;
  margin-top: 22px;
  padding: 22px;
  border: 1px solid var(--border);
  border-radius: 16px;
  background: var(--surface);
  scroll-margin-top: 18px;
}

.exam-shell--finished {
  background: linear-gradient(160deg, var(--surface-soft), var(--surface) 55%);
}

.exam-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 18px;
}

.exam-head-copy h2 {
  margin: 0 0 6px;
  color: var(--primary);
  font-size: clamp(19px, 2.6vw, 24px);
  letter-spacing: -0.03em;
}

.exam-head-copy p {
  margin: 0;
  max-width: 62ch;
  line-height: 1.5;
}

.exam-head-copy .exam-meta-line {
  margin-top: 5px;
  font-size: 11px;
}

.exam-head-side {
  display: grid;
  justify-items: end;
  gap: 8px;
}

.exam-timer {
  display: grid;
  min-width: 126px;
  padding: 9px 14px;
  border: 1px solid var(--border);
  border-radius: 12px;
  background: var(--surface);
  text-align: right;
}

.exam-timer-label {
  color: var(--muted);
  font-size: 10px;
  font-weight: 800;
  letter-spacing: 0.09em;
  text-transform: uppercase;
}

.exam-timer strong {
  color: var(--primary);
  font-size: 24px;
  font-variant-numeric: tabular-nums;
  letter-spacing: -0.02em;
}

.exam-timer--warning {
  border-color: color-mix(in srgb, var(--danger) 38%, var(--border));
  background: color-mix(in srgb, var(--danger) 6%, white);
}

.exam-timer--warning .exam-timer-label,
.exam-timer--warning strong {
  color: var(--danger);
}

.exam-progress {
  display: grid;
  gap: 7px;
}

.exam-progress-top {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
  font-size: 13px;
}

.progress-track {
  height: 9px;
  overflow: hidden;
  border-radius: 999px;
  background: color-mix(in srgb, var(--primary) 10%, white);
}

.progress-fill {
  display: block;
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, var(--accent), var(--primary));
  transition: width 240ms ease;
}

.exam-navigator {
  display: flex;
  flex-wrap: wrap;
  gap: 7px;
}

.nav-cell {
  width: 36px;
  min-height: 36px;
  padding: 0;
  border: 1px solid var(--border);
  border-radius: 9px;
  color: var(--muted);
  background: var(--surface);
  font-size: 12px;
  font-weight: 750;
  font-variant-numeric: tabular-nums;
}

.nav-cell.is-answered {
  border-color: color-mix(in srgb, var(--success) 45%, var(--border));
  color: var(--success);
  background: #eff8f2;
}

.nav-cell.is-skipped {
  border-color: color-mix(in srgb, var(--warning) 45%, var(--border));
  color: var(--warning);
  background: #fdf6e7;
}

.nav-cell.is-current {
  border-color: var(--primary);
  color: #fff;
  background: var(--primary);
  box-shadow: 0 4px 12px color-mix(in srgb, var(--primary) 26%, transparent);
}

.exam-legend {
  display: flex;
  flex-wrap: wrap;
  gap: 14px;
  color: var(--muted);
  font-size: 11px;
}

.legend-item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.legend-dot {
  width: 10px;
  height: 10px;
  border: 1px solid var(--border);
  border-radius: 3px;
  background: var(--surface);
}

.legend-dot--answered {
  border-color: color-mix(in srgb, var(--success) 45%, var(--border));
  background: #dff2e5;
}

.legend-dot--skipped {
  border-color: color-mix(in srgb, var(--warning) 45%, var(--border));
  background: #f8eccf;
}

.legend-dot--todo {
  background: var(--surface);
}

.legend-dot--current {
  border-color: var(--primary);
  background: var(--primary);
}

.exam-question {
  display: grid;
  gap: 12px;
  padding: 20px;
  border: 1px solid var(--border);
  border-radius: 13px;
  background: var(--surface);
}

.exam-question-head {
  display: flex;
  align-items: center;
  gap: 10px;
}

.exam-question-number {
  width: 32px;
  height: 32px;
  display: grid;
  flex: 0 0 auto;
  place-items: center;
  border-radius: 9px;
  color: #fff;
  background: var(--primary);
  font-size: 13px;
  font-weight: 800;
}

.exam-question-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.exam-question-head .icon-button {
  margin-left: auto;
}

.chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 3px 8px;
  border: 1px solid var(--border);
  border-radius: 999px;
  color: var(--primary);
  background: var(--surface-accent);
  font-size: 11px;
  font-weight: 700;
  white-space: nowrap;
}

.exam-points__item--full {
  border-color: color-mix(in srgb, var(--success) 45%, var(--border));
}

.exam-points__item--partial {
  border-color: color-mix(in srgb, var(--warning) 45%, var(--border));
}

.exam-points__item--none {
  border-color: color-mix(in srgb, var(--danger) 35%, var(--border));
}

.exam-points__status {
  margin-left: auto;
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 600;
  white-space: nowrap;
}

.exam-points__status--full {
  background: color-mix(in srgb, var(--success) 18%, var(--surface));
  color: var(--success);
}

.exam-points__status--partial {
  background: color-mix(in srgb, var(--warning) 20%, var(--surface));
  color: var(--warning);
}

.exam-points__status--none {
  background: color-mix(in srgb, var(--danger) 15%, var(--surface));
  color: var(--danger);
}

.exam-points__evidence {
  flex-basis: 100%;
  color: var(--muted);
  font-size: 12px;
}

.chip--muted {
  color: var(--muted);
  background: var(--surface-soft);
}

.chip--warning {
  background: color-mix(in srgb, var(--warning) 14%, var(--surface));
  color: var(--warning);
}

.chip--accent {
  color: var(--success);
  border-color: color-mix(in srgb, var(--success) 30%, var(--border));
  background: #eff8f2;
}

.exam-question-text {
  margin: 0;
  font-size: 16px;
  line-height: 1.6;
  white-space: pre-wrap;
}

.exam-question-score {
  margin: 0;
  color: var(--primary);
  font-size: 13px;
  font-weight: 700;
}

.exam-points {
  display: grid;
  gap: 6px;
  margin: 12px 0 0;
  padding: 0;
  list-style: none;
}

.exam-points__item {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 8px 12px;
  border: 1px solid var(--border);
  border-radius: 10px;
  background: var(--surface-soft);
  color: var(--muted);
  font-size: 14px;
}

.exam-points__item.hit {
  border-color: color-mix(in srgb, var(--success) 40%, var(--border));
  background: color-mix(in srgb, var(--success) 8%, var(--surface));
  color: var(--text);
}

.exam-points__mark {
  display: inline-flex;
  flex: 0 0 auto;
  align-items: center;
  justify-content: center;
  width: 20px;
  height: 20px;
  border-radius: 50%;
  background: var(--surface);
  color: var(--muted);
  font-size: 12px;
  font-weight: 700;
}

.exam-points__item.hit .exam-points__mark {
  background: var(--success);
  color: #fff;
}

.exam-feedback {
  margin: 0;
  padding: 10px 12px;
  border-left: 3px solid var(--accent);
  border-radius: 0 8px 8px 0;
  color: var(--muted);
  background: var(--surface-soft);
  font-size: 13px;
  line-height: 1.5;
  white-space: pre-wrap;
}

.exam-answer-label {
  margin-top: 4px;
}

.exam-answer {
  min-height: 130px;
  line-height: 1.55;
}

.exam-answer-foot {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  font-size: 12px;
}

.exam-answer-foot .secondary-button {
  margin-left: auto;
  min-height: 34px;
  padding: 6px 11px;
  font-size: 12px;
}

.voice-indicator {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--danger);
  font-size: 12px;
  font-weight: 700;
}

.voice-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--danger);
  animation: voice-pulse 1.1s ease-in-out infinite;
}

@keyframes voice-pulse {
  0%,
  100% {
    opacity: 1;
    transform: scale(1);
  }

  50% {
    opacity: 0.42;
    transform: scale(0.75);
  }
}

.voice-error {
  color: var(--danger);
  font-size: 12px;
}

.voice-hint {
  margin: 0;
  padding: 10px 12px;
  border: 1px dashed var(--border);
  border-radius: 9px;
  color: var(--muted);
  background: var(--surface-soft);
  font-size: 12px;
  line-height: 1.5;
}

.voice-hint .link-button {
  margin-left: 4px;
}

.exam-note {
  margin: 0;
  padding: 10px 12px;
  border: 1px solid var(--border);
  border-radius: 9px;
  font-size: 13px;
  line-height: 1.45;
}

.exam-note--success {
  border-color: color-mix(in srgb, var(--success) 30%, var(--border));
  color: var(--success);
  background: #f0f8f3;
}

.exam-note--warning {
  border-color: color-mix(in srgb, var(--warning) 32%, var(--border));
  color: var(--warning);
  background: #fdf7ea;
}

.exam-note--error {
  border-color: color-mix(in srgb, var(--danger) 30%, white);
  color: var(--danger);
  background: color-mix(in srgb, var(--danger) 5%, white);
}

.exam-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.exam-actions-spacer {
  flex: 1 1 auto;
}

.exam-confirm {
  display: grid;
  gap: 10px;
  padding: 16px;
  border: 1px solid color-mix(in srgb, var(--danger) 30%, var(--border));
  border-radius: 12px;
  background: color-mix(in srgb, var(--danger) 4%, white);
}

.exam-confirm h3 {
  margin: 0;
  font-size: 16px;
}

.exam-confirm p {
  margin: 0;
  color: var(--muted);
  font-size: 13px;
  line-height: 1.5;
}

.exam-empty {
  margin: 0;
  padding: 16px;
  border: 1px dashed var(--border);
  border-radius: 11px;
  color: var(--muted);
  background: var(--surface-soft);
  font-size: 13px;
  line-height: 1.5;
}

.exam-result {
  display: grid;
  gap: 15px;
  padding: 18px;
  border: 1px solid color-mix(in srgb, var(--accent) 42%, var(--border));
  border-radius: 14px;
  background: var(--surface);
}

.exam-result-main {
  display: flex;
  align-items: center;
  gap: 18px;
}

.exam-result-percent {
  min-width: 96px;
  padding: 10px 14px;
  border-radius: 12px;
  color: #fff;
  background: linear-gradient(140deg, var(--primary), var(--accent));
  font-size: 32px;
  font-weight: 800;
  font-variant-numeric: tabular-nums;
  letter-spacing: -0.04em;
  text-align: center;
}

.exam-result-main h3 {
  margin: 0 0 4px;
  font-size: 17px;
}

.exam-result-main p {
  margin: 4px 0;
}

.exam-review-note {
  color: var(--warning);
  font-size: 13px;
  font-weight: 650;
}

.exam-review-list {
  display: grid;
  gap: 9px;
}

.exam-review-item {
  display: grid;
  gap: 6px;
  padding: 12px 14px;
  border: 1px solid var(--border);
  border-radius: 10px;
  background: var(--surface-soft);
}

.exam-review-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.exam-review-text {
  margin: 0;
  font-size: 14px;
  line-height: 1.5;
}

.exam-review-answer {
  margin: 0;
  font-size: 13px;
  line-height: 1.5;
  white-space: pre-wrap;
}

.exam-log {
  display: grid;
  gap: 10px;
}

.log-toggle {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  width: 100%;
  padding: 12px 14px;
  border: 1px solid var(--border);
  border-radius: 11px;
  color: var(--primary);
  background: var(--surface);
  font-size: 13px;
  font-weight: 750;
  text-align: left;
}

.log-toggle .muted {
  font-size: 11px;
  font-weight: 500;
}

.exam-log-body {
  display: grid;
  gap: 10px;
  max-height: 380px;
  overflow-y: auto;
  padding: 13px;
  border: 1px solid var(--border);
  border-radius: 11px;
  background: var(--surface-soft);
}

.exam-log-item {
  max-width: 88%;
  padding: 11px 13px;
  border: 1px solid var(--border);
  border-radius: 11px 11px 11px 4px;
  background: var(--surface);
  overflow-wrap: anywhere;
}

.exam-log-item--user {
  justify-self: end;
  border-color: color-mix(in srgb, var(--accent) 35%, var(--border));
  border-radius: 11px 11px 4px 11px;
  background: var(--surface-accent);
}

.exam-log-item strong {
  font-size: 11px;
  letter-spacing: 0.04em;
  text-transform: uppercase;
  color: var(--muted);
}

.exam-log-item p {
  margin: 6px 0;
  font-size: 13px;
  line-height: 1.5;
  white-space: pre-wrap;
}

.exam-log-item small {
  color: var(--muted);
  font-size: 11px;
}

/*
|--------------------------------------------------------------------------
| Статистика
|--------------------------------------------------------------------------
*/
.stats-section {
  display: grid;
  gap: 13px;
}

.filter-bar {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(165px, 1fr));
  align-items: end;
  gap: 11px;
  padding: 14px;
  border: 1px solid var(--border);
  border-radius: 13px;
  background: var(--surface-soft);
}

.filter-bar label {
  font-size: 12px;
}

.filter-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 7px;
}

.filter-actions button {
  flex: 1 1 auto;
}

.inline-error {
  margin: 0;
  padding: 10px 12px;
  border: 1px solid color-mix(in srgb, var(--danger) 30%, white);
  border-radius: 9px;
  color: var(--danger);
  background: color-mix(in srgb, var(--danger) 5%, white);
  font-size: 13px;
  line-height: 1.45;
}

.kpi-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: 11px;
}

.kpi-card {
  display: grid;
  gap: 3px;
  padding: 15px 16px;
  border: 1px solid var(--border);
  border-radius: 13px;
  background: var(--surface);
}

.kpi-card--accent {
  border-color: color-mix(in srgb, var(--accent) 55%, var(--border));
  background: linear-gradient(150deg, var(--surface-accent), var(--surface));
}

.kpi-card--warning {
  border-color: color-mix(in srgb, var(--warning) 35%, var(--border));
  background: #fdf8ee;
}

.kpi-label {
  margin: 0;
  color: var(--muted);
  font-size: 11px;
  font-weight: 800;
  letter-spacing: 0.07em;
  text-transform: uppercase;
}

.kpi-value {
  color: var(--primary);
  font-size: 27px;
  font-variant-numeric: tabular-nums;
  font-weight: 800;
  letter-spacing: -0.03em;
  line-height: 1.1;
}

.kpi-card--warning .kpi-value {
  color: var(--warning);
}

.kpi-hint {
  margin: 0;
  color: var(--muted);
  font-size: 11px;
}

.stats-panels {
  display: grid;
  grid-template-columns: minmax(240px, 0.85fr) minmax(280px, 1.15fr);
  gap: 11px;
}

.stats-card {
  display: grid;
  gap: 11px;
  padding: 16px;
  border: 1px solid var(--border);
  border-radius: 13px;
  background: var(--surface);
}

.stats-card h3 {
  margin: 0;
  font-size: 14px;
}

.grade-bars {
  display: grid;
  gap: 9px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.grade-row {
  display: grid;
  grid-template-columns: minmax(108px, auto) 1fr 34px;
  align-items: center;
  gap: 9px;
  font-size: 12px;
}

.grade-row-label {
  color: var(--text);
  font-weight: 650;
}

.grade-track {
  height: 8px;
  overflow: hidden;
  border-radius: 999px;
  background: color-mix(in srgb, var(--primary) 9%, white);
}

.grade-fill {
  display: block;
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, var(--accent), var(--primary));
  transition: width 240ms ease;
}

.grade-count {
  color: var(--muted);
  font-variant-numeric: tabular-nums;
  text-align: right;
}

.table-scroll {
  overflow-x: auto;
}

.stats-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 14px;
}

.stats-table th,
.stats-table td {
  padding: 8px 9px;
  border-bottom: 1px solid var(--border);
  text-align: left;
  white-space: nowrap;
}

.stats-table th {
  color: var(--muted);
  font-size: 10px;
  font-weight: 800;
  letter-spacing: 0.06em;
  text-transform: uppercase;
}

.stats-table tbody tr:last-child td {
  border-bottom: 0;
}

.stats-table tbody tr:hover {
  background: var(--surface-soft);
}

.stats-skeleton {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: 11px;
}

.skeleton {
  display: block;
  height: 88px;
  border-radius: 13px;
  background: linear-gradient(
    100deg,
    var(--surface-soft) 20%,
    var(--surface-accent) 42%,
    var(--surface-soft) 64%
  );
  background-size: 240% 100%;
  animation: skeleton-shimmer 1.5s ease-in-out infinite;
}

@keyframes skeleton-shimmer {
  from {
    background-position: 120% 0;
  }

  to {
    background-position: -120% 0;
  }
}

/*
|--------------------------------------------------------------------------
| Попытки
|--------------------------------------------------------------------------
*/
.attempt-list {
  display: grid;
  gap: 8px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.attempt-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 15px;
  width: 100%;
  padding: 13px 15px;
  border: 1px solid var(--border);
  border-radius: 11px;
  color: var(--text);
  background: var(--surface-soft);
  text-align: left;
}

.attempt-card:hover,
.attempt-card.selected {
  border-color: var(--accent);
  background: var(--surface-accent);
}

.attempt-main {
  display: grid;
  gap: 3px;
  min-width: 0;
  overflow-wrap: anywhere;
}

.attempt-main small {
  font-size: 11px;
}

.attempt-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: 7px;
  flex: 0 0 auto;
}

.status-chip {
  display: inline-flex;
  align-items: center;
  padding: 3px 9px;
  border: 1px solid var(--border);
  border-radius: 999px;
  color: var(--muted);
  background: var(--surface);
  font-size: 10px;
  font-weight: 800;
  letter-spacing: 0.04em;
  text-transform: uppercase;
  white-space: nowrap;
}

.status-chip--in-progress {
  border-color: color-mix(in srgb, var(--accent) 55%, var(--border));
  color: var(--primary);
  background: var(--surface-accent);
}

.status-chip--graded {
  border-color: color-mix(in srgb, var(--success) 30%, var(--border));
  color: var(--success);
  background: #eff8f2;
}

.status-chip--expired,
.status-chip--abandoned {
  border-color: color-mix(in srgb, var(--danger) 24%, var(--border));
  color: var(--danger);
  background: color-mix(in srgb, var(--danger) 5%, white);
}

.status-chip--review {
  border-color: color-mix(in srgb, var(--warning) 32%, var(--border));
  color: var(--warning);
  background: #fdf7ea;
}

.attempt-questions {
  color: var(--muted);
  font-size: 10px;
  white-space: nowrap;
}

.attempt-total {
  margin: 0;
  font-size: 11px;
  text-align: right;
}

.attempt-percent {
  color: var(--primary);
  font-size: 13px;
  font-weight: 800;
  font-variant-numeric: tabular-nums;
}

.grade-pill {
  min-width: 24px;
  padding: 2px 7px;
  border-radius: 7px;
  color: #fff;
  background: var(--primary);
  font-size: 11px;
  font-weight: 800;
  text-align: center;
}

.attempt-open {
  color: var(--primary);
  font-size: 11px;
  font-weight: 700;
  white-space: nowrap;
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

.auth-hint {
  margin: 0;
  color: var(--muted);
  font-size: 13px;
  line-height: 1.5;
}

.muted {
  color: var(--muted);
  font-weight: 400;
  overflow-wrap: anywhere;
}

.inline-note {
  margin: 12px 0 0;
  padding: 10px 12px;
  border-radius: 12px;
  background: var(--surface-accent);
  color: var(--primary);
  font-size: 13px;
  line-height: 1.5;
  overflow-wrap: anywhere;
}

.inline-note strong {
  font-weight: 700;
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
  border-color: color-mix(in srgb, var(--success) 35%, var(--border));
  color: var(--success);
  background: color-mix(in srgb, var(--success) 8%, var(--surface));
}

.error {
  border-color: color-mix(in srgb, var(--danger) 30%, var(--border));
  color: var(--danger);
  background: color-mix(in srgb, var(--danger) 6%, var(--surface));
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

@media (max-width: 900px) {
  .stats-panels {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 720px) {
  .page {
    padding: 20px 12px;
  }

  .card {
    padding: 23px 18px;
    --card-pad-x: 18px;
    border-radius: 17px;
  }

  .app-nav {
    gap: 5px;
  }

  .admin-section,
  .dashboard-section,
  .stats-section {
    padding: 16px 14px;
  }

  .modal-backdrop {
    padding: 12px;
  }

  .modal {
    padding: 16px;
    border-radius: 14px;
    max-height: calc(100dvh - 24px);
  }

  .question-subject-bar label,
  .ai-generate label {
    flex-basis: 100%;
  }

  .question-subject-bar > button {
    width: 100%;
  }

  .ai-generate {
    padding: 12px;
  }

  .brand-header {
    align-items: flex-start;
    flex-direction: column;
    gap: 16px;
  }

  .header-tools {
    width: 100%;
    justify-content: space-between;
  }

  .welcome-block {
    align-items: flex-start;
    flex-direction: column;
  }

  .welcome-side {
    justify-items: start;
    width: 100%;
    text-align: left;
  }

  .sync-tools {
    justify-content: flex-start;
  }

  .subject-card,
  .attempt-card {
    align-items: flex-start;
    flex-direction: column;
  }

  .subject-card button {
    width: 100%;
  }

  .subject-actions {
    width: 100%;
    justify-content: stretch;
  }

  .subject-assessment-select,
  .discipline-assessment-select {
    width: 100%;
    max-width: none;
  }

  .assessment-card .button-row > button {
    flex: 1 1 auto;
  }

  .attempt-meta {
    justify-content: flex-start;
  }

  .attempt-total {
    text-align: left;
  }

  .exam-shell {
    padding: 17px;
  }

  .exam-head {
    flex-direction: column;
  }

  .exam-head-side {
    width: 100%;
    grid-auto-flow: column;
    align-items: center;
    justify-content: space-between;
  }

  .exam-timer {
    text-align: left;
  }

  .exam-result-main {
    align-items: flex-start;
    flex-direction: column;
    gap: 10px;
  }

  .exam-result-percent {
    min-width: 0;
    padding: 8px 16px;
    font-size: 26px;
  }

  .exam-actions > button {
    flex: 1 1 auto;
  }

  /* На узком экране кнопки экзамена — сетка 2×3, а не «лесенка». */
  .exam-actions {
    display: grid;
    grid-template-columns: 1fr 1fr;
  }

  .exam-actions > .danger-button {
    grid-column: 1 / -1;
  }

  .exam-actions-spacer {
    display: none;
  }

  .exam-answer-foot .secondary-button {
    margin-left: 0;
    width: 100%;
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

  .section-heading h2 {
    font-size: 17px;
  }

  .section-number {
    min-width: 36px;
    height: 36px;
    font-size: 10px;
  }

  .button-row > button {
    flex: 1 1 auto;
  }

  .filter-bar {
    grid-template-columns: 1fr;
    padding: 12px;
  }

  .kpi-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .kpi-value {
    font-size: 23px;
  }

  .grade-row {
    grid-template-columns: minmax(92px, auto) 1fr 28px;
    gap: 7px;
    font-size: 11px;
  }

  .nav-cell {
    width: 33px;
    min-height: 33px;
  }

  .exam-log-item {
    max-width: 100%;
  }

  .exam-head-side {
    grid-auto-flow: row;
    justify-items: stretch;
  }
}

/*
|--------------------------------------------------------------------------
| Низкий ландшафт (телефон повёрнут): экономим вертикаль и убираем
| «прилипший» навбар, который иначе съедает половину экрана.
|--------------------------------------------------------------------------
*/
@media (orientation: landscape) and (max-height: 540px) {
  .page {
    padding-top: 10px;
    padding-bottom: 20px;
  }

  .card {
    padding-bottom: 20px;
  }

  .brand-header {
    gap: 16px;
    padding-top: 12px;
    padding-bottom: 10px;
  }

  .app-nav {
    position: static;
  }

  .welcome-block {
    margin-top: 12px;
    padding-top: 14px;
    padding-bottom: 14px;
  }

  .admin-section {
    margin-top: 16px;
    padding-top: 14px;
  }

  .modal-backdrop {
    padding: 8px;
  }

  .modal {
    max-height: calc(100dvh - 16px);
    padding: 16px;
  }

  .discipline-hero,
  .exam-shell {
    padding: 14px;
  }
}

/* Тёмная тема должна закрывать и область overscroll за пределами .page. */
html:has(.page.theme-dark) {
  color-scheme: dark;
  background: #121212;
}

html:has(.page.theme-dark) body {
  background: #121212;
}

html:has(.page.theme-ritg.theme-dark) {
  background: #000;
}

html:has(.page.theme-ritg.theme-dark) body {
  background: #000;
}

/*
|--------------------------------------------------------------------------
| RITG: визуальные настройки под Android (BrandUi.kt)
|--------------------------------------------------------------------------
| Shape: кнопки-капсулы, поля 14, карточки 20; заголовки секций с
| короткой чертой; navy-баннер каталога и центрированная auth-шапка.
*/
.page.theme-ritg {
  color-scheme: light;
}

.page.theme-ritg.theme-dark {
  color-scheme: dark;
}

.page.theme-ritg .card {
  border-radius: 20px;
}

.page.theme-ritg .dashboard-section,
.page.theme-ritg .admin-section,
.page.theme-ritg .stats-section,
.page.theme-ritg .panel,
.page.theme-ritg .subject-card,
.page.theme-ritg .attempt-card,
.page.theme-ritg .kpi-card,
.page.theme-ritg .stats-card,
.page.theme-ritg .exam-shell,
.page.theme-ritg .auth-panel {
  border-radius: 20px;
}

.page.theme-ritg .item {
  border-radius: 14px;
}

.page.theme-ritg .section-kicker {
  display: flex;
  align-items: center;
  gap: 8px;
}

.page.theme-ritg .section-kicker::before {
  content: "";
  width: 18px;
  height: 2px;
  flex: 0 0 auto;
  border-radius: 2px;
  background: var(--primary);
}

.page.theme-ritg input:not([type="checkbox"]):not([type="radio"]),
.page.theme-ritg textarea,
.page.theme-ritg select {
  min-height: 48px;
  padding: 12px 14px;
  border-radius: 14px;
}

.page.theme-ritg .password-field input:not([type="checkbox"]):not([type="radio"]) {
  padding-right: 92px;
}

.page.theme-ritg button:where(:not(.secondary-button):not(.danger-button):not(.ghost-button):not(.icon-button):not(.link-button):not(.attempt-card):not(.nav-cell):not(.log-toggle)),
.page.theme-ritg .secondary-button,
.page.theme-ritg .danger-button {
  min-height: 50px;
  border-radius: 999px;
}

.page.theme-ritg .secondary-button {
  border: 1px solid color-mix(in srgb, var(--primary) 45%, transparent);
  color: var(--primary);
  background: transparent;
}

.page.theme-ritg .secondary-button:hover:not(:disabled) {
  border-color: var(--primary);
  background: color-mix(in srgb, var(--primary) 8%, transparent);
}

.page.theme-ritg .ghost-button,
.page.theme-ritg .icon-button,
.page.theme-ritg .link-button {
  border-radius: 999px;
}

.page.theme-ritg .kpi-label {
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0;
  text-transform: none;
}

.page.theme-ritg .kpi-card {
  background: var(--surface);
}

.page.theme-ritg .chip,
.page.theme-ritg .status-chip {
  border-radius: 999px;
}

/* Auth: BrandAuthHeader — центрированная шапка без логотипа-плитки. */
.page.theme-ritg .brand-header--auth {
  position: relative;
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  justify-items: center;
  gap: 0;
  padding: 10px 0 24px;
  border-bottom: 0;
}

.page.theme-ritg .brand-header--auth .brand-lockup {
  flex-direction: column;
  align-items: center;
  gap: 12px;
  text-align: center;
}

.page.theme-ritg .brand-header--auth .brand-mark {
  display: none;
}

.page.theme-ritg .brand-header--auth .brand-copy {
  display: grid;
  justify-items: center;
}

.page.theme-ritg .brand-header--auth .brand-kicker {
  margin: 0;
  padding: 6px 13px;
  border-radius: 999px;
  color: var(--primary);
  background: color-mix(in srgb, var(--primary) 12%, transparent);
  font-size: 11px;
  font-weight: 800;
  letter-spacing: 0.06em;
}

.page.theme-ritg.theme-dark .brand-header--auth .brand-kicker {
  color: #fff;
  background: rgb(255 255 255 / 12%);
}

.page.theme-ritg .brand-header--auth .brand-copy h1 {
  color: var(--text);
  font-size: 28px;
  font-weight: 700;
  letter-spacing: -0.02em;
  line-height: 1.2;
}

.page.theme-ritg .brand-header--auth .brand-subtitle {
  margin-top: 8px;
  color: var(--muted);
  font-size: 15px;
}

.page.theme-ritg .brand-header--auth .header-tools {
  position: absolute;
  top: 0;
  right: 0;
}

/* Каталог: BrandHeaderBanner — navy-баннер. */
.page.theme-ritg .brand-header--banner {
  position: relative;
  align-items: flex-start;
  padding: 52px 20px 18px;
  border: 0;
  border-radius: 20px;
  background: #182936;
}

.page.theme-ritg .brand-header--banner .brand-mark {
  display: none;
}

.page.theme-ritg .brand-header--banner .brand-copy {
  display: block;
}

.page.theme-ritg .brand-header--banner .brand-kicker {
  display: inline-flex;
  margin: 0;
  padding: 6px 13px;
  border-radius: 999px;
  color: #fff;
  background: rgb(255 255 255 / 12%);
  font-size: 11px;
  letter-spacing: 0.06em;
}

.page.theme-ritg .brand-header--banner .brand-copy h1 {
  margin-top: 12px;
  color: #fff;
  font-size: 19px;
  font-weight: 700;
  letter-spacing: -0.01em;
  line-height: 1.35;
}

.page.theme-ritg .brand-header--banner .brand-subtitle {
  margin-top: 6px;
  color: rgb(255 255 255 / 75%);
  font-size: 13px;
  line-height: 1.5;
}

.page.theme-ritg .brand-header--banner .header-tools {
  position: absolute;
  top: 12px;
  right: 12px;
}

.page.theme-ritg .brand-header--banner .ghost-button {
  border-color: rgb(255 255 255 / 28%);
  color: rgb(255 255 255 / 84%);
}

.page.theme-ritg .brand-header--banner .ghost-button:hover:not(:disabled) {
  border-color: #fff;
  color: #fff;
  background: rgb(255 255 255 / 10%);
}

.page.theme-ritg .brand-header--banner .theme-toggle {
  color: #fff;
}

@media (max-width: 720px) {
  .page.theme-ritg .brand-header--auth {
    padding-top: 52px;
  }

  .page.theme-ritg .brand-header--banner {
    padding-right: 16px;
    padding-left: 16px;
  }
}

@media (prefers-reduced-motion: reduce) {
  *,
  *::before,
  *::after {
    animation-duration: 0.001ms !important;
    animation-iteration-count: 1 !important;
    transition-duration: 0.001ms !important;
  }

  button:not(:disabled):hover {
    transform: none;
  }
}
</style>
