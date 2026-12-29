<?php

use Illuminate\Foundation\Inspiring;
use Illuminate\Support\Facades\Artisan;
use Illuminate\Support\Facades\Schedule;

Artisan::command('inspire', function () {
    $this->comment(Inspiring::quote());
})->purpose('Display an inspiring quote');

// Удаляем аккаунты, у которых истёк срок хранения (users.purge_after)
Schedule::command('accounts:purge')->dailyAt('03:30');
