<?php

namespace App\Console\Commands;

use Illuminate\Console\Command;
use Illuminate\Support\Facades\Mail;
use Throwable;

// Отправляет тестовое письмо через настроенный SMTP.
class SendTestMail extends Command
{
    protected $signature = 'mail:test {email : Адрес получателя}';

    protected $description = 'Отправляет тестовое письмо для проверки почты';

    public function handle(): int
    {
        $email = trim((string) $this->argument('email'));

        try {
            Mail::raw(
                "Тестовое письмо от платформы аттестации.\nЕсли вы его получили, почта настроена верно.",
                function ($message) use ($email): void {
                    $message->to($email)->subject('Проверка почты');
                }
            );
        } catch (Throwable $error) {
            $this->error('Не удалось отправить письмо: '.$error->getMessage());

            return self::FAILURE;
        }

        $this->info('Письмо отправлено на '.$email);

        return self::SUCCESS;
    }
}
