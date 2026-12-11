// Простейший CDP-пробник: логинится в веб и обходит экраны, собирая текст и ошибки.
// Запуск: node tools/ui_probe.mjs http://localhost:3000 admin@ulstu.ru Admin12345

const base = process.argv[2] || 'http://localhost:3000'
const email = process.argv[3] || 'admin@ulstu.ru'
const password = process.argv[4] || 'Admin12345'

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))

const list = await (await fetch('http://127.0.0.1:9222/json/list')).json()
const target = list.find((item) => item.type === 'page')

if (!target) {
  console.error('no page target; запустите Edge с --remote-debugging-port=9222')
  process.exit(1)
}

const ws = new WebSocket(target.webSocketDebuggerUrl)
const pending = new Map()
const errors = []
let nextId = 0

ws.onmessage = (event) => {
  const message = JSON.parse(event.data)

  if (message.id && pending.has(message.id)) {
    const { resolve, reject } = pending.get(message.id)
    pending.delete(message.id)

    if (message.error) reject(new Error(message.error.message))
    else resolve(message.result)

    return
  }

  if (message.method === 'Runtime.exceptionThrown') {
    errors.push('exception: ' + (message.params.exceptionDetails?.text || 'unknown'))
  }

  if (message.method === 'Runtime.consoleAPICalled' && message.params.type === 'error') {
    errors.push('console: ' + message.params.args.map((arg) => arg.value ?? arg.description ?? '').join(' '))
  }
}

await new Promise((resolve) => (ws.onopen = resolve))

function send(method, params = {}) {
  return new Promise((resolve, reject) => {
    const id = ++nextId
    pending.set(id, { resolve, reject })
    ws.send(JSON.stringify({ id, method, params }))
  })
}

async function evaluate(expression) {
  const result = await send('Runtime.evaluate', {
    expression,
    returnByValue: true,
    awaitPromise: true,
    userGesture: true,
  })

  if (result.exceptionDetails) {
    return { error: result.exceptionDetails.text }
  }

  return result.result.value
}

await send('Runtime.enable')
await send('Page.enable')
await send('Emulation.setDeviceMetricsOverride', {
  width: 1440,
  height: 900,
  deviceScaleFactor: 1,
  mobile: false,
})
await send('Network.enable')
await send('Network.clearBrowserCookies')
await send('Page.navigate', { url: base })
await sleep(4000)

console.log('=== initial ===')
console.log((await evaluate('document.body.innerText')).slice(0, 600))

const submitted = await evaluate(`(() => {
  const emailInput = document.querySelector('input[type="email"]')
  const passwordInput = document.querySelector('input[type="password"]')

  if (!emailInput || !passwordInput) return 'no login form'

  const setValue = (element, value) => {
    element.value = value
    element.dispatchEvent(new Event('input', { bubbles: true }))
    element.dispatchEvent(new Event('change', { bubbles: true }))
  }

  setValue(emailInput, ${JSON.stringify(email)})
  setValue(passwordInput, ${JSON.stringify(password)})

  const form = emailInput.closest('form')
  if (form?.requestSubmit) form.requestSubmit()
  else form?.querySelector('button[type="submit"]')?.click()

  return 'submitted'
})()`)

console.log('login:', submitted)
await sleep(6000)

console.log(' nav:', JSON.stringify(await evaluate(`[...document.querySelectorAll('.app-nav__item')].map((item) => item.textContent.trim())`)))

console.log('=== after login ===')
console.log((await evaluate('document.body.innerText')).slice(0, 900))

const apiStatuses = await evaluate(`(async () => {
  const paths = {
    me: '/api/mobile/me',
    subjects: '/api/mobile/subjects',
    ai: '/api/mobile/ai',
    directions: '/api/mobile/directions',
    stats: '/api/admin/stats',
  }
  const result = {}

  for (const [key, path] of Object.entries(paths)) {
    try {
      const response = await fetch('http://localhost:8000' + path, {
        credentials: 'include',
        headers: { Accept: 'application/json' },
      })
      result[key] = response.status
    } catch (error) {
      result[key] = 'error'
    }
  }

  return result
})()`)

console.log('\n=== api statuses (session) ===')
console.log(JSON.stringify(apiStatuses))

const scenario = process.argv[5] || ''

const fs = await import('node:fs')
const os = await import('node:os')
const pathModule = await import('node:path')

async function waitFor(expression, timeoutMs = 120000) {
  const started = Date.now()

  while (Date.now() - started < timeoutMs) {
    if (await evaluate(expression)) return true
    await sleep(1000)
  }

  return false
}

if (scenario === 'admin-edit') {
  await evaluate(`(() => {
    const button = [...document.querySelectorAll('.app-nav__item')]
      .find((item) => item.textContent.includes('Вопросы и ИИ'))
    button?.click()
  })()`)
  await sleep(1500)

  const chosen = await evaluate(`(() => {
    const select = [...document.querySelectorAll('select')]
      .find((item) => [...item.options].some((option) => option.textContent.includes('Демонстрационный предмет')))

    if (!select) return 'no select'

    const option = [...select.options].find((item) => item.textContent.includes('Демонстрационный предмет'))
    select.value = option.value
    select.dispatchEvent(new Event('change', { bubbles: true }))
    return option.value
  })()`)

  console.log('subject select:', chosen)
  await sleep(2500)

  const history = await evaluate(`(() => ({
    present: document.body.innerText.includes('История генерации'),
    rows: [...document.querySelectorAll('.generation-history li')].map((item) => item.textContent.trim()).slice(0, 5),
    kpi: [...document.querySelectorAll('.home-kpi .kpi-value')].map((item) => item.textContent.trim()),
  }))()`)

  console.log('history:', JSON.stringify(history))

  const editClicked = await evaluate(`(() => {
    const item = [...document.querySelectorAll('.admin-item')]
      .find((element) => element.textContent.includes('Пунктов'))

    if (!item) return 'no question item'

    const button = [...item.querySelectorAll('button')]
      .find((element) => element.textContent.trim() === 'Изменить')

    if (!button) return 'no edit button'

    button.click()
    return true
  })()`)

  await sleep(1200)
  const state = await evaluate(`(() => {
    const forms = [...document.querySelectorAll('.subject-form')]
    const form = forms.find((element) => element.querySelector('h3')?.textContent.includes('вопрос'))
      || forms[forms.length - 1]

    return {
      textarea: form?.querySelector('textarea')?.value || '',
      heading: form?.querySelector('h3')?.textContent || '',
      questionText: [...document.querySelectorAll('.admin-item')]
        .find((element) => element.textContent.includes('Пунктов'))
        ?.querySelector('p')?.textContent || '',
    }
  })()`)

  console.log('\n=== admin-edit ===')
  console.log(JSON.stringify({ editClicked, ...state }).slice(0, 1800))

  console.log('\n=== runtime errors ===')
  console.log(errors.length === 0 ? 'none' : errors.join('\n'))
  ws.close()
  process.exit(0)
}

if (scenario === 'student-exam') {
  const started = await evaluate(`(() => {
    const button = [...document.querySelectorAll('button')]
      .find((item) => /^(Начать|Продолжить)/.test(item.textContent.trim()))

    if (!button) return false

    button.click()
    return button.textContent.trim()
  })()`)

  console.log('start exam:', started)
  await sleep(4000)

  const text = await evaluate('document.body.innerText')
  console.log('\n=== exam screen ===')
  console.log(String(text).replace(/\n{2,}/g, '\n').slice(0, 1600))

  const controls = await evaluate(`(() => ({
    textarea: Boolean(document.querySelector('#exam-answer')),
    buttons: [...document.querySelectorAll('button')].map((item) => item.textContent.trim()).filter(Boolean).slice(0, 40),
    navCells: document.querySelectorAll('.nav-cell').length,
  }))()`)

  console.log('\n=== exam controls ===')
  console.log(JSON.stringify(controls))

  console.log('\n=== runtime errors ===')
  console.log(errors.length === 0 ? 'none' : errors.join('\n'))
  ws.close()
  process.exit(0)
}

if (scenario === 'student-draft') {
  const started = await evaluate(`(() => {
    const button = [...document.querySelectorAll('button')]
      .find((item) => /^(Начать|Продолжить)/.test(item.textContent.trim()))

    if (!button) return false

    button.click()
    return true
  })()`)

  await sleep(3500)

  const typed = await evaluate(`(() => {
    const textarea = document.querySelector('#exam-answer')

    if (!textarea) return 'no textarea'

    textarea.value = 'Черновик ответа 12345'
    textarea.dispatchEvent(new Event('input', { bubbles: true }))

    const key = Object.keys(localStorage).find((item) => item.startsWith('aiplat.exam.drafts.'))

    return { key: key || null, saved: key ? localStorage.getItem(key) : null }
  })()`)

  console.log('started:', started)
  console.log('typed:', JSON.stringify(typed))

  await send('Page.reload')
  await sleep(4500)

  const restored = await evaluate(`(() => {
    const textarea = document.querySelector('#exam-answer')
    return {
      visible: Boolean(document.querySelector('#exam-shell')),
      value: textarea?.value ?? null,
    }
  })()`)

  console.log('after reload:', JSON.stringify(restored))

  console.log('\n=== runtime errors ===')
  console.log(errors.length === 0 ? 'none' : errors.join('\n'))
  ws.close()
  process.exit(0)
}

if (scenario === 'visual') {
  const metrics = await evaluate(`(() => {
    const style = (element) => (element ? getComputedStyle(element) : null)
    const page = document.querySelector('.page')
    const pageStyle = getComputedStyle(page)
    const nav = document.querySelector('.app-nav')
    const active = document.querySelector('.app-nav__item.active')
    const card = document.querySelector('.card')
    const button = [...document.querySelectorAll('.dashboard-section button')]
      .find((item) => !item.classList.contains('secondary-button'))
    const muted = document.querySelector('.muted')
    const heading = document.querySelector('.welcome-block h2')

    const contrast = (foreground, background) => {
      const parse = (value) => {
        const match = value.match(/rgba?\(([^)]+)\)/)
        if (!match) return null
        const parts = match[1].split(',').map((part) => parseFloat(part))
        return parts.slice(0, 3)
      }
      const luminance = (rgb) => {
        if (!rgb) return null
        const channels = rgb.map((value) => {
          const channel = value / 255
          return channel <= 0.03928 ? channel / 12.92 : ((channel + 0.055) / 1.055) ** 2.4
        })
        return 0.2126 * channels[0] + 0.7152 * channels[1] + 0.0722 * channels[2]
      }
      const first = luminance(parse(foreground))
      const second = luminance(parse(background))
      if (first === null || second === null) return null
      const light = Math.max(first, second)
      const dark = Math.min(first, second)
      return Math.round(((light + 0.05) / (dark + 0.05)) * 100) / 100
    }

    const mutedColor = muted ? style(muted).color : ''

    return {
      pageBg: pageStyle.backgroundColor,
      textColor: pageStyle.color,
      primary: pageStyle.getPropertyValue('--primary').trim(),
      cardRadius: card ? style(card).borderRadius : null,
      cardWidth: card ? Math.round(card.getBoundingClientRect().width) : null,
      navPosition: nav ? style(nav).position : null,
      navHeight: nav ? Math.round(nav.getBoundingClientRect().height) : null,
      activeBg: active ? style(active).backgroundColor : null,
      activeColor: active ? style(active).color : null,
      buttonBg: button ? style(button).backgroundColor : null,
      buttonRadius: button ? style(button).borderRadius : null,
      headingSize: heading ? style(heading).fontSize : null,
      fontFamily: getComputedStyle(document.body).fontFamily,
      overflowX: document.documentElement.scrollWidth - window.innerWidth,
      pageText: pageStyle.color,
      pageBackground: pageStyle.backgroundColor,
      mutedText: mutedColor,
      overflowing: [...document.querySelectorAll('body *')]
        .filter((element) => {
          const rect = element.getBoundingClientRect()
          return rect.width > 0 && rect.right > window.innerWidth + 1
        })
        .slice(0, 8)
        .map((element) => ({
          tag: element.tagName,
          className: String(element.className).slice(0, 60),
          right: Math.round(element.getBoundingClientRect().right),
          width: Math.round(element.getBoundingClientRect().width),
        })),
    }
  })()`)

  console.log('\n=== visual metrics ===')
  console.log(JSON.stringify(metrics, null, 2))

  const elements = await evaluate(`(() => {
    const measure = (selector) => {
      const element = document.querySelector(selector)

      if (!element) return null

      const style = getComputedStyle(element)
      const rect = element.getBoundingClientRect()

      return {
        height: Math.round(rect.height),
        radius: style.borderRadius,
        padding: style.padding,
        fontSize: style.fontSize,
        background: style.backgroundColor,
      }
    }

    return {
      primaryButton: measure('.welcome-block button, .section-heading ~ button'),
      secondaryButton: measure('.secondary-button'),
      chip: measure('.chip'),
      sectionTitle: measure('.section-heading h2'),
      item: measure('.item'),
      table: measure('.stats-table'),
    }
  })()`)

  console.log('\n=== element metrics ===')
  console.log(JSON.stringify(elements, null, 2))

  await send('Emulation.setEmulatedMedia', {
    features: [{ name: 'prefers-color-scheme', value: 'dark' }],
  })
  await sleep(400)

  const dark = await evaluate(`(() => {
    const style = getComputedStyle(document.querySelector('.page'))
    return {
      background: style.backgroundColor,
      text: style.color,
      surface: style.getPropertyValue('--surface').trim(),
      primary: style.getPropertyValue('--primary').trim(),
    }
  })()`)

  console.log('\n=== dark mode ===')
  console.log(JSON.stringify(dark, null, 2))

  await send('Emulation.setEmulatedMedia', { features: [] })

  await send('Emulation.setDeviceMetricsOverride', {
    width: 390,
    height: 844,
    deviceScaleFactor: 2,
    mobile: true,
  })
  await sleep(600)

  const mobile = await evaluate(`(() => {
    const card = document.querySelector('.card')
    const nav = document.querySelector('.app-nav')

    return {
      overflowX: document.documentElement.scrollWidth - window.innerWidth,
      cardWidth: card ? Math.round(card.getBoundingClientRect().width) : null,
      navScrollable: nav ? nav.scrollWidth > nav.clientWidth : null,
    }
  })()`)

  console.log('\n=== mobile 390x844 ===')
  console.log(JSON.stringify(mobile, null, 2))

  console.log('\n=== runtime errors ===')
  console.log(errors.length === 0 ? 'none' : errors.join('\n'))
  ws.close()
  process.exit(0)
}

if (scenario === 'review') {
  await evaluate(`(() => {
    const button = [...document.querySelectorAll('.app-nav__item')]
      .find((item) => item.textContent.includes('Результаты'))
    button?.click()
  })()`)
  await sleep(1200)

  const opened = await evaluate(`(() => {
    const card = [...document.querySelectorAll('.attempt-card')]
      .find((item) => item.textContent.includes('проверен') || item.textContent.includes('%'))

    if (!card) return false

    card.click()
    return true
  })()`)

  await sleep(2500)

  const review = await evaluate(`(() => ({
    examVisible: Boolean(document.querySelector('#exam-shell')),
    points: document.querySelectorAll('.exam-points__item').length,
    hits: document.querySelectorAll('.exam-points__item.hit').length,
    feedback: [...document.querySelectorAll('.exam-feedback')]
      .map((item) => item.textContent.trim().slice(0, 80))
      .slice(0, 3),
    warningChips: [...document.querySelectorAll('.chip--warning')]
      .map((item) => item.textContent.trim()),
  }))()`)

  const bodyText = await evaluate('document.body.innerText')

  console.log('\n=== review ===')
  console.log(JSON.stringify({ opened, ...review }, null, 2))
  console.log('body tail:', String(bodyText).slice(-400))

  console.log('\n=== runtime errors ===')
  console.log(errors.length === 0 ? 'none' : errors.join('\n'))
  ws.close()
  process.exit(0)
}

if (scenario === 'register') {
  await evaluate(`(() => {
    const button = [...document.querySelectorAll('button')]
      .find((item) => item.textContent.trim() === 'Выйти')
    button?.click()
  })()`)
  await sleep(1500)

  const email = `probe.${Date.now()}@ulstu.ru`
  const password = 'ProbePass12345'

  const opened = await evaluate(`(() => {
    const tab = [...document.querySelectorAll('button')]
      .find((item) => item.textContent.trim() === 'Регистрация')

    if (!tab) return false

    tab.click()
    return true
  })()`)

  await sleep(800)

  const filled = await evaluate(`(() => {
    const set = (element, value) => {
      element.value = value
      element.dispatchEvent(new Event('input', { bubbles: true }))
      element.dispatchEvent(new Event('change', { bubbles: true }))
    }

    const text = document.querySelector('input[type="text"]')
    const mail = document.querySelector('input[type="email"]')
    const checkbox = document.querySelector('input[type="checkbox"]')

    if (!text || !mail) return 'no form'

    set(text, 'Проверочный Студент')
    set(mail, ${JSON.stringify(email)})
    if (checkbox) checkbox.click()

    return 'filled'
  })()`)

  await sleep(600)

  const requested = await evaluate(`(() => {
    const button = [...document.querySelectorAll('button')]
      .find((item) => item.textContent.includes('Получить код'))

    if (!button || button.disabled) return false

    button.click()
    return true
  })()`)

  await sleep(2500)

  const mailbox = await (await fetch('http://localhost:8026/api/v1/messages?limit=5')).json()
  const latest = mailbox.messages?.[0]
  const latestTo = latest?.To?.[0]?.Address || null
  const detail = latest
    ? await (await fetch(`http://localhost:8026/api/v1/message/${latest.ID}`)).json()
    : null
  const code = String(detail?.Text || '').match(/\b(\d{6})\b/)?.[1] || null

  console.log('register:', JSON.stringify({ opened, filled, requested, email, latestTo, code }))
  console.log(
    'mailboxes:',
    JSON.stringify((mailbox.messages || []).map((item) => item.To?.[0]?.Address)),
  )

  if (code) {
    await evaluate(`(() => {
      const set = (element, value) => {
        element.value = value
        element.dispatchEvent(new Event('input', { bubbles: true }))
        element.dispatchEvent(new Event('change', { bubbles: true }))
      }

      const codeInput = document.querySelector('input[inputmode="numeric"]')
      const passwords = [...document.querySelectorAll('input[type="password"]')]

      if (codeInput) set(codeInput, ${JSON.stringify(code)})
      if (passwords[0]) set(passwords[0], ${JSON.stringify(password)})
      if (passwords[1]) set(passwords[1], ${JSON.stringify(password)})

      const submit = [...document.querySelectorAll('button')]
        .find((item) => item.textContent.includes('Подтвердить почту'))
      submit?.click()
    })()`)

    await sleep(4000)
  }

  const result = await evaluate(`(() => ({
    loggedIn: document.body.innerText.includes('Здравствуйте'),
    navItems: [...document.querySelectorAll('.app-nav__item')].map((item) => item.textContent.trim()),
    note: document.querySelector('.message, .error')?.textContent?.trim() || null,
  }))()`)

  const bodyAfter = await evaluate('document.body.innerText')
  console.log('after register:', JSON.stringify(result))
  console.log('body after:', String(bodyAfter).replace(/\n{2,}/g, '\n').slice(0, 700))
  console.log('registered email:', email)

  console.log('\n=== runtime errors ===')
  console.log(errors.length === 0 ? 'none' : errors.join('\n'))
  ws.close()
  process.exit(0)
}

if (scenario === 'student-finish') {
  const started = await evaluate(`(() => {
    const button = [...document.querySelectorAll('button')]
      .find((item) => /^(Начать|Продолжить)/.test(item.textContent.trim()))

    if (!button) return false

    button.click()
    return true
  })()`)

  const examReady = await waitFor(`Boolean(document.querySelector('#exam-answer'))`, 15000)
  console.log('start:', JSON.stringify({ started, examReady }))

  await evaluate(`(() => {
    const textarea = document.querySelector('#exam-answer')

    if (!textarea) return false

    textarea.value = 'Нормализация устраняет избыточность данных и уменьшает дублирование записей.'
    textarea.dispatchEvent(new Event('input', { bubbles: true }))
    return true
  })()`)

  await sleep(500)

  const answered = await evaluate(`(() => {
    const button = [...document.querySelectorAll('button')]
      .find((item) => item.textContent.trim() === 'Ответить')

    if (!button || button.disabled) return false

    button.click()
    return true
  })()`)

  console.log('answer clicked:', answered)

  const saved = await waitFor(`(() => {
    const button = [...document.querySelectorAll('button')]
      .find((item) => item.textContent.trim() === 'Ответить')
    return Boolean(button) && !button.disabled
  })()`, 90000)

  console.log('answer saved:', saved)

  await evaluate(`(() => {
    const button = [...document.querySelectorAll('button')]
      .find((item) => item.textContent.includes('Завершить экзамен'))
    button?.click()
  })()`)
  await sleep(600)

  await evaluate(`(() => {
    const button = [...document.querySelectorAll('button')]
      .find((item) => item.textContent.includes('Да, завершить'))
    button?.click()
  })()`)

  const finished = await waitFor(`Boolean(document.querySelector('.exam-result'))`, 150000)

  const outcome = await evaluate(`(() => ({
    finished: Boolean(document.querySelector('.exam-result')),
    percent: document.querySelector('.exam-result-percent')?.textContent.trim() || null,
    reviewPoints: document.querySelectorAll('.exam-points__item').length,
    feedback: [...document.querySelectorAll('.exam-feedback')]
      .map((item) => item.textContent.trim().slice(0, 70))
      .slice(0, 3),
  }))()`)

  console.log('finish:', JSON.stringify({ finished, ...outcome }, null, 2))

  console.log('\n=== runtime errors ===')
  console.log(errors.length === 0 ? 'none' : errors.join('\n'))
  ws.close()
  process.exit(0)
}

if (scenario === 'admin-create') {
  const subjectName = `Probe предмет ${Date.now() % 100000}`
  const questionText = `Probe вопрос ${Date.now() % 100000}`

  await evaluate(`(() => {
    const button = [...document.querySelectorAll('.app-nav__item')]
      .find((item) => item.textContent.includes('Предметы'))
    button?.click()
  })()`)
  await sleep(900)

  const filled = await evaluate(`(() => {
    const set = (element, value) => {
      element.value = value
      element.dispatchEvent(new Event('input', { bubbles: true }))
      element.dispatchEvent(new Event('change', { bubbles: true }))
    }

    const field = (needle) => [...document.querySelectorAll('.subject-form label')]
      .find((label) => label.textContent.includes(needle))
      ?.querySelector('input, textarea, select')

    const name = field('Название')
    const count = field('Вопросов в попытке')
    const duration = field('Время на попытку')
    const passing = field('Проходной балл')

    if (!name) return 'no name field'

    set(name, ${JSON.stringify(subjectName)})
    if (count) set(count, '1')
    if (duration) set(duration, '15')
    if (passing) set(passing, '60')

    return 'filled'
  })()`)

  await sleep(400)

  const created = await evaluate(`(() => {
    const button = [...document.querySelectorAll('.subject-form button')]
      .find((item) => item.textContent.includes('Создать предмет'))

    if (!button || button.disabled) return false

    button.click()
    return true
  })()`)

  await sleep(2500)

  const subjectPresent = await evaluate(`document.body.innerText.includes(${JSON.stringify(subjectName)})`)

  await evaluate(`(() => {
    const button = [...document.querySelectorAll('.app-nav__item')]
      .find((item) => item.textContent.includes('Вопросы и ИИ'))
    button?.click()
  })()`)
  await sleep(1200)

  const selected = await evaluate(`(() => {
    const select = [...document.querySelectorAll('select')]
      .find((item) => [...item.options].some((option) => option.textContent.includes(${JSON.stringify(subjectName)})))

    if (!select) return 'no select'

    const option = [...select.options].find((item) => item.textContent.includes(${JSON.stringify(subjectName)}))
    select.value = option.value
    select.dispatchEvent(new Event('change', { bubbles: true }))
    return option.value
  })()`)

  await sleep(2500)

  const questionFilled = await evaluate(`(() => {
    const set = (element, value) => {
      element.value = value
      element.dispatchEvent(new Event('input', { bubbles: true }))
    }

    const form = [...document.querySelectorAll('.subject-form')]
      .find((item) => item.querySelector('h3')?.textContent.includes('Добавить вопрос'))

    if (!form) return 'no question form'

    const text = form.querySelector('textarea')
    const points = [...form.querySelectorAll('textarea')][1]

    set(text, ${JSON.stringify(questionText)})
    if (points) set(points, 'Ключевой пункт | нормализация')

    return 'filled'
  })()`)

  await sleep(400)

  const questionCreated = await evaluate(`(() => {
    const form = [...document.querySelectorAll('.subject-form')]
      .find((item) => item.querySelector('h3')?.textContent.includes('Добавить вопрос'))

    const button = form ? [...form.querySelectorAll('button')].find((item) => item.textContent.includes('Добавить в банк')) : null

    if (!button || button.disabled) return false

    button.click()
    return true
  })()`)

  await sleep(2500)

  const questionPresent = await evaluate(`document.body.innerText.includes(${JSON.stringify(questionText)})`)

  console.log('\n=== admin-create ===')
  console.log(JSON.stringify({ subjectName, questionText, filled, created, subjectPresent, selected, questionFilled, questionCreated, questionPresent }, null, 2))

  console.log('\n=== runtime errors ===')
  console.log(errors.length === 0 ? 'none' : errors.join('\n'))
  ws.close()
  process.exit(0)
}

if (scenario === 'admin-upload') {
  const fileName = `probe-material-${Date.now() % 100000}.txt`
  const filePath = pathModule.join(os.tmpdir(), fileName)
  fs.writeFileSync(filePath, 'Нормализация устраняет избыточность данных и уменьшает дублирование записей.')

  await evaluate(`(() => {
    const button = [...document.querySelectorAll('.app-nav__item')]
      .find((item) => item.textContent.includes('Вопросы и ИИ'))
    button?.click()
  })()`)
  await sleep(1200)

  await evaluate(`(() => {
    const select = [...document.querySelectorAll('select')]
      .find((item) => [...item.options].some((option) => option.textContent.includes('Демонстрационный предмет')))

    if (!select) return false

    const option = [...select.options].find((item) => item.textContent.includes('Демонстрационный предмет'))
    select.value = option.value
    select.dispatchEvent(new Event('change', { bubbles: true }))
    return true
  })()`)
  await sleep(2500)

  await evaluate(`(() => {
    const form = [...document.querySelectorAll('form.material-upload')]
      .find((item) => item.textContent.includes('Добавить файл в общий банк'))

    if (form) form.id = 'probe-bank-form'
    return Boolean(form)
  })()`)

  const formContext = await evaluate(`(() => {
    const form = document.querySelector('#probe-bank-form')
    if (!form) return 'no form'
    return {
      section: form.closest('section')?.querySelector('h2, h3')?.textContent?.trim() || null,
      label: form.querySelector('label')?.textContent?.trim().slice(0, 60) || null,
      hidden: form.offsetParent === null,
    }
  })()`)

  console.log('bank form:', JSON.stringify(formContext))

  const documentNode = await send('DOM.getDocument')
  const fileNode = await send('DOM.querySelector', {
    nodeId: documentNode.root.nodeId,
    selector: '#probe-bank-form input[type="file"]',
  })

  console.log('file input node:', fileNode.nodeId)

  if (fileNode.nodeId) {
    await send('DOM.setFileInputFiles', { files: [filePath], nodeId: fileNode.nodeId })
  }

  await sleep(700)

  const uploadClicked = await evaluate(`(() => {
    const form = document.querySelector('#probe-bank-form')
    const button = form ? [...form.querySelectorAll('button')].find((item) => item.type === 'submit') : null

    if (!button || button.disabled) return false

    button.click()
    return true
  })()`)

  await sleep(4000)

  const materialPresent = await evaluate(`document.body.innerText.includes(${JSON.stringify(fileName)})`)

  const aiSaved = await evaluate(`(() => {
    const button = [...document.querySelectorAll('button')]
      .find((item) => item.textContent.includes('Сохранить модели'))

    if (!button || button.disabled) return 'skipped'

    button.click()
    return 'clicked'
  })()`)

  await sleep(1500)

  const aiNote = await evaluate(`(() => {
    const node = [...document.querySelectorAll('.message, .error')].find((item) => item.textContent.trim())
    return node ? node.textContent.trim().slice(0, 120) : null
  })()`)

  console.log('\n=== admin-upload ===')
  console.log(JSON.stringify({ fileName: fileName, uploadClicked, materialPresent, aiSaved, aiNote }, null, 2))

  console.log('\n=== runtime errors ===')
  console.log(errors.length === 0 ? 'none' : errors.join('\n'))
  ws.close()
  process.exit(0)
}

if (scenario === 'admin-misc') {
  const email = `probe.user.${Date.now() % 1000000}@ulstu.ru`

  await evaluate(`(() => {
    const button = [...document.querySelectorAll('.app-nav__item')]
      .find((item) => item.textContent.includes('Пользователи'))
    button?.click()
  })()`)
  await sleep(900)

  const filled = await evaluate(`(() => {
    const set = (element, value) => {
      element.value = value
      element.dispatchEvent(new Event('input', { bubbles: true }))
      element.dispatchEvent(new Event('change', { bubbles: true }))
    }

    const form = [...document.querySelectorAll('form.subject-form')]
      .find((item) => item.textContent.includes('Новый пользователь'))

    if (!form) return 'no user form'

    const fields = [...form.querySelectorAll('label')]
    const pick = (needle) => fields.find((label) => label.textContent.includes(needle))
      ?.querySelector('input, select, textarea')

    set(pick('ФИО'), 'Проверка Пользователь')
    set(pick('Почта'), ${JSON.stringify(email)})
    set(pick('Пароль'), 'ProbePass12345')

    return 'filled'
  })()`)

  await sleep(400)

  const created = await evaluate(`(() => {
    const form = [...document.querySelectorAll('form.subject-form')]
      .find((item) => item.textContent.includes('Новый пользователь'))
    const button = form ? [...form.querySelectorAll('button')].find((item) => item.textContent.includes('Добавить пользователя')) : null

    if (!button || button.disabled) return false

    button.click()
    return true
  })()`)

  await sleep(2500)

  const userPresent = await evaluate(`document.body.innerText.includes(${JSON.stringify(email)})`)

  // Результаты: фильтр по дисциплине и экспорт CSV
  await evaluate(`(() => {
    const button = [...document.querySelectorAll('.app-nav__item')]
      .find((item) => item.textContent.includes('Результаты'))
    button?.click()
  })()`)
  await sleep(1500)

  const filtered = await evaluate(`(() => {
    const select = [...document.querySelectorAll('.filter-bar select')][0]

    if (!select) return 'no filter'

    const option = [...select.options].find((item) => item.textContent.includes('Демонстрационный'))
    if (!option) return 'no option'

    select.value = option.value
    select.dispatchEvent(new Event('change', { bubbles: true }))
    return 'selected'
  })()`)

  await sleep(500)

  await evaluate(`(() => {
    const button = [...document.querySelectorAll('.filter-actions button')]
      .find((item) => item.textContent.includes('Показать'))
    button?.click()
  })()`)
  await sleep(2500)

  const filteredCount = await evaluate(`document.querySelectorAll('.attempt-list .attempt-card').length`)

  const exportStatus = await evaluate(`(async () => {
    try {
      const response = await fetch('http://localhost:8000/api/attempts/export?format=csv', {
        credentials: 'include',
        headers: { Accept: 'text/csv' },
      })
      const text = await response.text()
      return { status: response.status, rows: text.split(String.fromCharCode(10)).length }
    } catch (error) {
      return { error: String(error && error.message ? error.message : error) }
    }
  })()`)

  console.log('\n=== admin-misc ===')
  console.log(JSON.stringify({ email, filled, created, userPresent, filtered, filteredCount, exportStatus }, null, 2))

  console.log('\n=== runtime errors ===')
  console.log(errors.length === 0 ? 'none' : errors.join('\n'))
  ws.close()
  process.exit(0)
}

if (scenario === 'subject-edit') {
  const gotoSubjects = `(() => {
    const button = [...document.querySelectorAll('.app-nav__item')]
      .find((item) => item.textContent.includes('Предметы'))
    button?.click()
  })()`

  await evaluate(gotoSubjects)
  await sleep(1000)

  const editClicked = await evaluate(`(() => {
    const card = [...document.querySelectorAll('.admin-item')]
      .find((item) => item.textContent.includes('Демонстрационный предмет'))

    if (!card) return false

    const button = [...card.querySelectorAll('button')]
      .find((item) => item.textContent.trim() === 'Изменить')

    if (!button) return false

    button.click()
    return true
  })()`)

  await sleep(700)

  const changed = await evaluate(`(() => {
    const form = [...document.querySelectorAll('form.subject-form')]
      .find((item) => item.textContent.includes('Редактировать предмет'))

    if (!form) return false

    const duration = [...form.querySelectorAll('label')]
      .find((label) => label.textContent.includes('Время на попытку'))
      ?.querySelector('input')

    if (!duration) return false

    duration.value = '16'
    duration.dispatchEvent(new Event('input', { bubbles: true }))

    const save = [...form.querySelectorAll('button')]
      .find((item) => item.textContent.includes('Сохранить изменения'))

    if (!save || save.disabled) return false

    save.click()
    return true
  })()`)

  await sleep(2000)

  const saveNote = await evaluate(`(() => {
    const node = [...document.querySelectorAll('.message')].find((item) => item.textContent.trim())
    return node ? node.textContent.trim() : null
  })()`)

  const toggled = await evaluate(`(() => {
    const card = [...document.querySelectorAll('.admin-item')]
      .find((item) => item.textContent.includes('Демонстрационный предмет'))

    const button = card ? [...card.querySelectorAll('button')]
      .find((item) => ['Деактивировать', 'Активировать'].includes(item.textContent.trim())) : null

    if (!button) return 'no button'

    button.click()
    return button.textContent.trim()
  })()`)

  await sleep(1500)

  const toggleNote = await evaluate(`(() => {
    const node = [...document.querySelectorAll('.message')].find((item) => item.textContent.trim())
    return node ? node.textContent.trim() : null
  })()`)

  console.log('\n=== subject-edit ===')
  console.log(JSON.stringify({ editClicked, changed, saveNote, toggled, toggleNote }, null, 2))

  console.log('\n=== runtime errors ===')
  console.log(errors.length === 0 ? 'none' : errors.join('\n'))
  ws.close()
  process.exit(0)
}

if (scenario === 'profile-password') {
  const changePassword = async (from, to) => {
    await evaluate(`(() => {
      const button = [...document.querySelectorAll('.app-nav__item')]
        .find((item) => item.textContent.includes('Профиль'))
      button?.click()
    })()`)
    await sleep(1400)

    await evaluate(`(() => {
      const set = (element, value) => {
        element.value = value
        element.dispatchEvent(new Event('input', { bubbles: true }))
        element.dispatchEvent(new Event('change', { bubbles: true }))
      }

      const form = [...document.querySelectorAll('form.panel')]
        .find((item) => item.textContent.includes('Смена пароля'))

      if (!form) return false

      const passwords = [...form.querySelectorAll('input[type="password"]')]
      if (passwords[0]) set(passwords[0], ${JSON.stringify(from)})
      if (passwords[1]) set(passwords[1], ${JSON.stringify(to)})
      if (passwords[2]) set(passwords[2], ${JSON.stringify(to)})

      return true
    })()`)

    await sleep(500)

    await evaluate(`(() => {
      const form = [...document.querySelectorAll('form.panel')]
        .find((item) => item.textContent.includes('Смена пароля'))
      const button = form ? [...form.querySelectorAll('button')].find((item) => item.textContent.includes('Сменить пароль')) : null
      if (button && !button.disabled) button.click()
    })()`)

    await sleep(2000)

    return evaluate(`(() => {
      const node = [...document.querySelectorAll('.message, .error')].find((item) => item.textContent.trim())
      return node ? node.textContent.trim() : null
    })()`)
  }

  const first = await changePassword('Student12345', 'TempPass12345')
  const second = await changePassword('TempPass12345', 'Student12345')

  console.log('\n=== profile-password ===')
  console.log(JSON.stringify({ first, second }, null, 2))

  console.log('\n=== runtime errors ===')
  console.log(errors.length === 0 ? 'none' : errors.join('\n'))
  ws.close()
  process.exit(0)
}

if (scenario === 'darkaudit') {
  const state = await evaluate(`document.querySelector('.page')?.className || ''`)

  if (!state.includes('theme-dark')) {
    await evaluate(`document.querySelector('.theme-toggle')?.click()`)
    await sleep(600)
  }

  const styles = await evaluate(`(() => {
    const read = (selector) => {
      const element = document.querySelector(selector)
      if (!element) return null
      const style = getComputedStyle(element)
      return { background: style.backgroundColor, color: style.color }
    }

    const whites = [...document.querySelectorAll('body *')]
      .filter((element) => {
        const style = getComputedStyle(element)
        return style.backgroundColor === 'rgb(255, 255, 255)'
      })
      .slice(0, 10)
      .map((element) => element.tagName + '.' + String(element.className).slice(0, 40))

    return {
      page: read('.page'),
      card: read('.card'),
      panel: read('.panel'),
      item: read('.admin-item'),
      stats: read('.stats-card'),
      table: read('.stats-table'),
      input: read('input'),
      whites,
    }
  })()`)

  console.log('\n=== darkaudit ===')
  console.log(JSON.stringify(styles, null, 2))

  console.log('\n=== runtime errors ===')
  console.log(errors.length === 0 ? 'none' : errors.join('\n'))
  ws.close()
  process.exit(0)
}

if (scenario === 'qdebug') {
  await evaluate(`(() => {
    const button = [...document.querySelectorAll('.app-nav__item')]
      .find((item) => item.textContent.includes('Вопросы'))
    button?.click()
  })()`)
  await sleep(1200)

  const before = await evaluate(`(() => {
    const bar = document.querySelector('.question-subject-bar')
    return {
      bar: Boolean(bar),
      html: bar ? bar.outerHTML.slice(0, 300) : null,
      options: bar ? [...bar.querySelectorAll('option')].map((item) => item.textContent.trim()) : [],
    }
  })()`)

  const selected = await evaluate(`(() => {
    const select = document.querySelector('.question-subject-bar select')
    if (!select) return 'no select'
    const option = [...select.options].find((item) => item.textContent.includes('Демонстрационный'))
    if (!option) return 'no option'
    select.value = option.value
    select.dispatchEvent(new Event('change', { bubbles: true }))
    return option.value
  })()`)

  await sleep(2500)

  const after = await evaluate(`(() => {
    const bar = document.querySelector('.question-subject-bar')
    return {
      bar: Boolean(bar),
      value: bar?.querySelector('select')?.value || null,
      buttons: bar ? [...bar.querySelectorAll('button')].map((item) => item.textContent.trim()) : [],
      body: document.body.innerText.slice(-300),
    }
  })()`)

  await evaluate(`(() => {
    const button = [...document.querySelectorAll('.app-nav__item')]
      .find((item) => item.textContent.includes('Предметы'))
    button?.click()
  })()`)
  await sleep(1200)

  const apiCheck = await evaluate(`(async () => {
    try {
      const response = await fetch('http://localhost:8000/api/admin/subjects', {
        credentials: 'include',
        headers: { Accept: 'application/json' },
      })
      const json = await response.json()
      return { status: response.status, type: Array.isArray(json.data) ? 'array' : typeof json.data, length: Array.isArray(json.data) ? json.data.length : null }
    } catch (error) {
      return { error: String(error && error.message ? error.message : error) }
    }
  })()`)

  const subjectsScreen = await evaluate(`(() => ({
    cards: document.querySelectorAll('.admin-item').length,
    body: document.body.innerText.slice(-200),
  }))()`)

  console.log('\n=== qdebug ===')
  console.log(JSON.stringify({ before, selected, after, apiCheck, subjectsScreen }, null, 2))

  console.log('\n=== runtime errors ===')
  console.log(errors.length === 0 ? 'none' : errors.join('\n'))
  ws.close()
  process.exit(0)
}

if (scenario === 'redesign') {
  const clickNav = (label) => evaluate(`(() => {
    const button = [...document.querySelectorAll('.app-nav__item')]
      .find((item) => item.textContent.includes(${JSON.stringify(label)}))
    button?.click()
    return Boolean(button)
  })()`)

  const toggled = await evaluate(`(() => {
    const button = document.querySelector('.theme-toggle')
    if (!button) return false
    button.click()
    return true
  })()`)
  await sleep(600)

  const dark = await evaluate(`(() => {
    const page = getComputedStyle(document.querySelector('.page'))
    const input = document.querySelector('input[type="email"]')
    const style = input ? getComputedStyle(input) : null

    return {
      pageBg: page.backgroundColor,
      text: page.color,
      inputBg: style?.backgroundColor || null,
      inputColor: style?.color || null,
    }
  })()`)

  // возвращаем светлую для дальнейших проверок
  await evaluate(`document.querySelector('.theme-toggle')?.click()`)
  await sleep(500)

  await clickNav('Пользователи')
  await sleep(1000)

  const users = await evaluate(`(() => ({
    addButton: [...document.querySelectorAll('button')].some((item) => item.textContent.includes('Добавить пользователя')),
    inlineForm: [...document.querySelectorAll('.admin-section:not([style*="display: none"]) form.subject-form')].length,
    dialogOpen: Boolean(document.querySelector('.modal')),
  }))()`)

  await evaluate(`(() => {
    const button = [...document.querySelectorAll('button')].find((item) => item.textContent.includes('Добавить пользователя'))
    button?.click()
  })()`)
  await sleep(500)

  const userDialog = await evaluate(`(() => ({
    open: Boolean(document.querySelector('.modal')),
    fields: [...document.querySelectorAll('.modal input')].length,
  }))()`)

  await evaluate(`document.querySelector('.modal-close')?.click()`)
  await sleep(300)

  await clickNav('Предметы')
  await sleep(1000)

  const subjects = await evaluate(`(() => {
    const text = document.body.innerText
    return {
      addButton: [...document.querySelectorAll('button')].some((item) => item.textContent.includes('Добавить предмет')),
      inlineForm: [...document.querySelectorAll('.admin-section:not([style*="display: none"]) form.subject-form')].length,
      hasPassingScore: text.includes('Проходной балл'),
      hasAvailableFrom: text.includes('Доступ с'),
      hasDeactivate: text.includes('Деактивировать'),
      hasDeleteFile: text.includes('Удалить файл'),
    }
  })()`)

  await evaluate(`(() => {
    const button = [...document.querySelectorAll('button')].find((item) => item.textContent.includes('Добавить предмет'))
    button?.click()
  })()`)
  await sleep(500)

  const subjectDialog = await evaluate(`(() => {
    const modal = document.querySelector('.modal')
    return {
      open: Boolean(modal),
      fields: modal ? [...modal.querySelectorAll('input, textarea, select')].length : 0,
      labels: modal ? modal.innerText.slice(0, 220) : null,
    }
  })()`)

  await evaluate(`document.querySelector('.modal-close')?.click()`)
  await sleep(300)

  await clickNav('Вопросы')
  await sleep(1000)

  const questionsBefore = await evaluate(`(() => ({
    select: Boolean(document.querySelector('.question-subject-bar select')),
    button: [...document.querySelectorAll('button')].some((item) => item.textContent.includes('Управление вопросами')),
    managerVisible: Boolean(document.querySelector('.question-manager')),
  }))()`)

  await evaluate(`(() => {
    const select = document.querySelector('.question-subject-bar select')
    const option = select ? [...select.options].find((item) => item.textContent.includes('Демонстрационный')) : null
    if (!select || !option) return false
    select.value = option.value
    select.dispatchEvent(new Event('change', { bubbles: true }))
    return true
  })()`)
  await sleep(2200)

  const afterSelect = await evaluate(`(() => ({
    value: document.querySelector('.question-subject-bar select')?.value || null,
    buttons: [...document.querySelectorAll('.question-subject-bar button')]
      .map((item) => ({ text: item.textContent.trim(), disabled: item.disabled })),
  }))()`)

  await evaluate(`(() => {
    const button = [...document.querySelectorAll('.question-subject-bar button')]
      .find((item) => item.textContent.includes('Управление вопросами'))
    if (button && !button.disabled) button.click()
  })()`)
  await sleep(600)

  const questionsDialog = await evaluate(`(() => {
    const modal = document.querySelector('.modal')
    return {
      open: Boolean(modal),
      generate: modal ? modal.innerText.includes('Сгенерировать вопросы') : false,
      addManual: modal ? modal.innerText.includes('Добавить в банк') : false,
      close: Boolean(document.querySelector('.modal-close')),
    }
  })()`)

  console.log('\n=== redesign ===')
  console.log(JSON.stringify({
    toggled,
    dark,
    users,
    userDialog,
    subjects,
    subjectDialog,
    questionsBefore,
    afterSelect,
    questionsDialog,
  }, null, 2))

  console.log('\n=== runtime errors ===')
  console.log(errors.length === 0 ? 'none' : errors.join('\n'))
  ws.close()
  process.exit(0)
}

if (scenario === 'theme') {
  await evaluate(`(() => {
    const button = [...document.querySelectorAll('button')].find((item) => item.textContent.trim() === 'Выйти')
    button?.click()
  })()`)
  await sleep(1500)

  const read = () => evaluate(`(() => {
    const page = getComputedStyle(document.querySelector('.page'))
    const input = document.querySelector('input[type="email"]')
    const inputStyle = input ? getComputedStyle(input) : null

    return {
      pageBg: page.backgroundColor,
      text: page.color,
      inputBg: inputStyle?.backgroundColor || null,
      inputColor: inputStyle?.color || null,
      themeClass: document.querySelector('.page')?.className || null,
    }
  })()`)

  const light = await read()

  await evaluate(`document.querySelector('.theme-toggle')?.click()`)
  await sleep(500)
  const dark = await read()

  await evaluate(`document.querySelector('.theme-toggle')?.click()`)
  await sleep(500)
  const back = await read()

  console.log('\n=== theme ===')
  console.log(JSON.stringify({ light, dark, back }, null, 2))

  console.log('\n=== runtime errors ===')
  console.log(errors.length === 0 ? 'none' : errors.join('\n'))
  ws.close()
  process.exit(0)
}

if (scenario === 'admin5') {
  const expected = {
    'Пользователи': ['Новый пользователь', 'Добавить пользователя', 'Поиск по ФИО'],
    'Предметы': ['Новый предмет', 'Учебный материал для генерации вопросов', 'Удалить'],
    'Вопросы': ['Предмет для вопросов', 'Сгенерировать вопросы ИИ', 'Добавить в банк'],
    'Результаты': ['Статистика по дисциплинам', 'По направлениям', 'Попыток'],
    'ИИ': ['Модели и промпты', 'Модель генерации вопросов', 'Сохранить модели'],
  }

  const results = {}

  for (const [label, markers] of Object.entries(expected)) {
    await evaluate(`(() => {
      const button = [...document.querySelectorAll('.app-nav__item')]
        .find((item) => item.textContent.includes(${JSON.stringify(label)}))
      button?.click()
    })()`)
    await sleep(1200)

    if (label === 'Вопросы') {
      await evaluate(`(() => {
        const select = [...document.querySelectorAll('select')]
          .find((item) => [...item.options].some((option) => option.textContent.includes('Демонстрационный предмет')))

        if (!select) return false

        const option = [...select.options].find((item) => item.textContent.includes('Демонстрационный предмет'))
        select.value = option.value
        select.dispatchEvent(new Event('change', { bubbles: true }))
        return true
      })()`)
      await sleep(2200)
    }

    results[label] = await evaluate(`(() => {
      const text = document.body.innerText.toLowerCase()
      return {
        missing: ${JSON.stringify(markers)}.filter((marker) => !text.includes(marker.toLowerCase())),
      }
    })()`)
  }

  console.log('\n=== admin5 ===')
  console.log(JSON.stringify(results, null, 2))

  console.log('\n=== runtime errors ===')
  console.log(errors.length === 0 ? 'none' : errors.join('\n'))
  ws.close()
  process.exit(0)
}

const screens = ['Пользователи', 'Предметы', 'Вопросы', 'Результаты', 'ИИ']

for (const screen of screens) {
  const clicked = await evaluate(`(() => {
    const button = [...document.querySelectorAll('.app-nav__item')]
      .find((item) => item.textContent.includes(${JSON.stringify(screen)}))

    if (!button) return false

    button.click()
    return true
  })()`)

  await sleep(1200)
  const text = await evaluate('document.body.innerText')

  console.log(`\n=== ${screen} (clicked=${clicked}) ===`)
  console.log(String(text).replace(/\n{2,}/g, '\n').slice(0, 700))

  if (screen === 'Результаты') {
    const cards = await evaluate(`[...document.querySelectorAll('.stats-card h3')].map((item) => item.textContent.trim())`)

    console.log('stats cards:', JSON.stringify(cards))
  }

  if (screen === 'Пользователи') {
    const users = await evaluate(`(() => ({
      search: document.body.innerText.includes('Поиск по ФИО'),
      accounts: document.querySelectorAll('.user-management .item').length,
    }))()`)

    console.log('users screen:', JSON.stringify(users))
  }
}

const detail = await evaluate(`(() => {
  const button = [...document.querySelectorAll('button')]
    .find((item) => item.textContent.trim() === 'Подробнее')

  if (!button) return false

  button.click()
  return true
})()`)

if (detail) {
  await sleep(1500)
  const text = await evaluate('document.body.innerText')

  console.log('\n=== discipline detail ===')
  console.log(String(text).replace(/\n{2,}/g, '\n').slice(0, 1200))
}

if (detail) {
  const html = await evaluate(`(() => {
    const index = document.body.innerHTML.indexOf('Server Error')
    return index === -1 ? '' : document.body.innerHTML.slice(Math.max(0, index - 400), index + 200)
  })()`)

  if (html) {
    console.log('\n=== server error context ===')
    console.log(html)
    console.log('url:', await evaluate('location.href'))
  }
}

console.log('\n=== runtime errors ===')
console.log(errors.length === 0 ? 'none' : errors.join('\n'))

ws.close()
