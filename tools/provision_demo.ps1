# Создание демонстрационных учётных записей и предмета через мобильный API.
# Запуск: powershell -ExecutionPolicy Bypass -File tools\provision_demo.ps1
$ErrorActionPreference = 'Stop'
$base = 'http://localhost:8000'
$adminEmail = 'admin@ulstu.ru'
$adminPassword = 'Admin12345!'
$studentEmail = 'student@ulstu.ru'
$studentPassword = 'Student12345!'

function Api {
    param(
        [string]$Method,
        [string]$Path,
        $Body = $null,
        [string]$Token = ''
    )

    $headers = @{ Accept = 'application/json' }
    if ($Token) { $headers['Authorization'] = "Bearer $Token" }

    $params = @{
        Method      = $Method
        Uri         = "$base$Path"
        Headers     = $headers
        ContentType = 'application/json; charset=utf-8'
    }
    if ($null -ne $Body) {
        $params['Body'] = ($Body | ConvertTo-Json -Depth 10 -Compress)
    }

    try {
        return Invoke-RestMethod @params
    } catch {
        $detail = $_.ErrorDetails.Message
        throw "HTTP $($_.Exception.Response.StatusCode.value__) $Path :: $detail"
    }
}

Write-Host '1. Ждём backend...'
$health = $null
for ($i = 0; $i -lt 60; $i++) {
    try {
        $health = Invoke-RestMethod "$base/api/health" -TimeoutSec 5
        if ($health.status -eq 'ok') { break }
    } catch { Start-Sleep -Seconds 5 }
}
if (-not $health -or $health.status -ne 'ok') { throw 'backend не отвечает на /api/health' }
Write-Host "   backend: $($health.status)"

Write-Host '2. Вход администратора...'
$admin = Api POST '/api/mobile/auth/login' @{
    email      = $adminEmail
    password   = $adminPassword
    deviceName = 'provision-script'
}
$adminToken = $admin.data.token
Write-Host "   admin token: $($adminToken.Substring(0, 12))..."

Write-Host '3. Направления...'
$directions = Api GET '/api/mobile/directions'
$direction = $directions.data[0]

Write-Host "4. Студент ($studentEmail), направление: $($direction.title)..."
try {
    $student = Api POST '/api/mobile/admin/users' @{
        full_name    = 'Демонстрационный Студент'
        email        = $studentEmail
        password     = $studentPassword
        role         = 'student'
        direction_id = $direction.id
    } $adminToken
    Write-Host "   создан: $($student.data.id)"
} catch {
    Write-Host "   уже существует или ошибка: $($_.Exception.Message)"
}

Write-Host '5. Демонстрационный предмет...'
$subject = Api POST '/api/mobile/admin/subjects' @{
    title              = 'Демонстрационный предмет'
    description        = 'Предмет для проверки платформы: два вопроса по нормализации баз данных.'
    status             = 'published'
    is_active          = $true
    questions_count    = 2
    duration_minutes   = 20
    passing_score      = 60
    max_attempts       = 5
    shuffle_questions  = $false
} $adminToken
$subjectId = $subject.data.id
Write-Host "   subject: $subjectId ($($subject.data.title))"

Write-Host '6. Вопросы...'
$questions = @(
    @{
        text = 'Что такое нормализация базы данных?'
        points = @(
            @{ text = 'Нормализация устраняет избыточность данных'; quote = 'Нормализация — это процесс устранения избыточности в базе данных.'; weight = 1 },
            @{ text = 'Нормализация уменьшает дублирование и предотвращает аномалии'; quote = 'уменьшить дублирование данных и предотвратить аномалии при обновлении, вставке и удалении записей.'; weight = 1 }
        )
    },
    @{
        text = 'Что требует первая нормальная форма?'
        points = @(
            @{ text = 'Все атрибуты должны быть атомарными'; quote = 'Первая нормальная форма требует, чтобы все атрибуты были атомарными, то есть неделимыми.'; weight = 1 }
        )
    }
)

foreach ($q in $questions) {
    try {
        $created = Api POST "/api/mobile/admin/subjects/$subjectId/questions" $q $adminToken
        Write-Host "   + $($created.data.text)"
    } catch {
        Write-Host "   ! $($_.Exception.Message)"
    }
}

Write-Host '7. Проверка входа студента...'
$studentLogin = Api POST '/api/mobile/auth/login' @{
    email      = $studentEmail
    password   = $studentPassword
    deviceName = 'provision-script'
}
Write-Host "   student token: $($studentLogin.data.token.Substring(0, 12))..."

Write-Host ''
Write-Host '=== ГОТОВО ==='
Write-Host "Админ:   $adminEmail / $adminPassword"
Write-Host "Студент: $studentEmail / $studentPassword"
Write-Host "Предмет: Демонстрационный предмет ($subjectId)"
