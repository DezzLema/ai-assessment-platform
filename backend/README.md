<p align="center"><a href="https://laravel.com" target="_blank"><img src="https://raw.githubusercontent.com/laravel/art/master/logo-lockup/5%20SVG/2%20CMYK/1%20Full%20Color/laravel-logolockup-cmyk-red.svg" width="400" alt="Laravel Logo"></a></p>

<p align="center">
<a href="https://github.com/laravel/framework/actions"><img src="https://github.com/laravel/framework/workflows/tests/badge.svg" alt="Build Status"></a>
<a href="https://packagist.org/packages/laravel/framework"><img src="https://img.shields.io/packagist/dt/laravel/framework" alt="Total Downloads"></a>
<a href="https://packagist.org/packages/laravel/framework"><img src="https://img.shields.io/packagist/v/laravel/framework" alt="Latest Stable Version"></a>
<a href="https://packagist.org/packages/laravel/framework"><img src="https://img.shields.io/packagist/l/laravel/framework" alt="License"></a>
</p>

## Экзаменационное ядро (backend)

Backend — Laravel 12 API для веб-админки, Android и iOS. Попытка — это набор
вопросов (`attempt_questions`), а не один вопрос; контракт зафиксирован в
[`docs/exam-flow.md`](../docs/exam-flow.md).

- Вопросы выбирает сервер: активный банк предмета (`status=active`, не удалён),
  перемешивание при `shuffle_questions`, количество — `questions_count`
  (по умолчанию 10); если банк пуст, вопросы генерируются через `ai-agent` по
  `material_chunks`.
- Сроки и лимиты проверяет сервер: `available_from` / `available_until`,
  `duration_minutes` (`expires_at = min(start + duration, available_until)`),
  `max_attempts`. Активная попытка возвращается вместо новой, просроченная
  закрывается как `expired`.
- Баллы считает `App\Services\AttemptScoringService`: по ключевым пунктам —
  детерминированно (вес зачтённых пунктов / общий вес × `max_score`), без
  пунктов — через `ai-agent /answers/grade`; недоступность ИИ оставляет балл
  `null` и `needs_review`. Итог: `earned_points`, `max_points`, `percent`,
  `grade_code` (порог «3» — `passing_score`, «4» — 75%, «5» — 90%).
- `App\Services\AttemptService` — старт, ответ/пропуск, завершение, лог
  диалога в `attempt_messages`.
- `App\Support\AttemptPresenter` отдаёт одинаковый payload веб- и
  мобильному API: вопросы, счётчики, `remainingSeconds`, `messages`.

Ключевые маршруты: `POST /api/subjects/{subject}/attempts`,
`PATCH /api/attempts/{attempt}/questions/{position}`,
`POST /api/attempts/{attempt}/complete`, `GET /api/admin/stats`,
`GET /api/attempts/export`, `POST /api/me/password`; мобильные —
`POST /api/mobile/attempts/start`, `PATCH /api/mobile/attempts/{id}/questions/{position}`,
`POST /api/mobile/attempts/{id}/complete`, `GET /api/mobile/attempts/{id}/messages`,
`POST /api/mobile/admin/subjects/{id}/questions/generate`.
Офлайн-снимок `POST /api/mobile/attempts` сохранён, но сервер перепроверяет
каждый ответ и игнорирует клиентские `percent`/`grade_code`.

Администраторы создаются сидом при первом запуске: `admin@ritg.ru` (РИТГ) и
`admin@ulstu.ru` (ВТ), пароль по умолчанию у обоих — `Admin12345`
(переопределяется `RITG_ADMIN_PASSWORD` / `MOBILE_FIRST_ADMIN_PASSWORD`).
Смените пароли после первого входа; сид не перезаписывает существующие записи.

### Очистка удалённых аккаунтов

```bash
php artisan accounts:purge
```

Команда удаляет аккаунты, у которых истёк `purge_after` (30 дней после удаления
из приложения) и нет истории попыток; аккаунты с попытками анонимизируются
(ФИО, почта, пароль, направление). Запускается ежедневно из
`routes/console.php`.

### Проверки

```bash
php artisan test
php artisan route:list --path=api
```

Обязательные наборы: `ExamFlowTest`, `MobileIntegrationTest`,
`AccountLifecycleTest`, `AiAgentConfigTest`.

## About Laravel

Laravel is a web application framework with expressive, elegant syntax. We believe development must be an enjoyable and creative experience to be truly fulfilling. Laravel takes the pain out of development by easing common tasks used in many web projects, such as:

- [Simple, fast routing engine](https://laravel.com/docs/routing).
- [Powerful dependency injection container](https://laravel.com/docs/container).
- Multiple back-ends for [session](https://laravel.com/docs/session) and [cache](https://laravel.com/docs/cache) storage.
- Expressive, intuitive [database ORM](https://laravel.com/docs/eloquent).
- Database agnostic [schema migrations](https://laravel.com/docs/migrations).
- [Robust background job processing](https://laravel.com/docs/queues).
- [Real-time event broadcasting](https://laravel.com/docs/broadcasting).

Laravel is accessible, powerful, and provides tools required for large, robust applications.

## Learning Laravel

Laravel has the most extensive and thorough [documentation](https://laravel.com/docs) and video tutorial library of all modern web application frameworks, making it a breeze to get started with the framework. You can also check out [Laravel Learn](https://laravel.com/learn), where you will be guided through building a modern Laravel application.

If you don't feel like reading, [Laracasts](https://laracasts.com) can help. Laracasts contains thousands of video tutorials on a range of topics including Laravel, modern PHP, unit testing, and JavaScript. Boost your skills by digging into our comprehensive video library.

## Laravel Sponsors

We would like to extend our thanks to the following sponsors for funding Laravel development. If you are interested in becoming a sponsor, please visit the [Laravel Partners program](https://partners.laravel.com).

### Premium Partners

- **[Vehikl](https://vehikl.com)**
- **[Tighten Co.](https://tighten.co)**
- **[Kirschbaum Development Group](https://kirschbaumdevelopment.com)**
- **[64 Robots](https://64robots.com)**
- **[Curotec](https://www.curotec.com/services/technologies/laravel)**
- **[DevSquad](https://devsquad.com/hire-laravel-developers)**
- **[Redberry](https://redberry.international/laravel-development)**
- **[Active Logic](https://activelogic.com)**

## Contributing

Thank you for considering contributing to the Laravel framework! The contribution guide can be found in the [Laravel documentation](https://laravel.com/docs/contributions).

## Code of Conduct

In order to ensure that the Laravel community is welcoming to all, please review and abide by the [Code of Conduct](https://laravel.com/docs/contributions#code-of-conduct).

## Security Vulnerabilities

If you discover a security vulnerability within Laravel, please send an e-mail to Taylor Otwell via [taylor@laravel.com](mailto:taylor@laravel.com). All security vulnerabilities will be promptly addressed.

## License

The Laravel framework is open-sourced software licensed under the [MIT license](https://opensource.org/licenses/MIT).
