<?php

use Illuminate\Support\Facades\Route;

// Стартовая страница Laravel, в работе не используется
Route::get('/', function () {
    return view('welcome');
});
