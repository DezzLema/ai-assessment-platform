<?php

use Illuminate\Foundation\Inspiring;
use Illuminate\Support\Facades\Artisan;
use Illuminate\Support\Facades\Schedule;

Artisan::command('inspire', function () {
    $this->comment(Inspiring::quote());
})->purpose('Display an inspiring quote');

/*
 * Физическая очистка аккаунтов после 30-дневного срока (users.purge_after).
 * Запускается раз в сутки; при большом объёме обрабатывает чанками.
 */
Schedule::command('accounts:purge')->dailyAt('03:30');
