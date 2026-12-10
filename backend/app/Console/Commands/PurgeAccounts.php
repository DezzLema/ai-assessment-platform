<?php

namespace App\Console\Commands;

use App\Models\EmailVerificationCode;
use App\Models\User;
use Illuminate\Console\Command;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Schema;
use Illuminate\Support\Str;

/**
 * Физическая очистка аккаунтов, удалённых из приложения более 30 дней назад
 * (`users.purge_after`).
 *
 * Попытки и их результаты нельзя терять, поэтому аккаунт с историей
 * анонимизируется, а аккаунт без истории — удаляется полностью.
 */
class PurgeAccounts extends Command
{
    protected $signature = 'accounts:purge';

    protected $description = 'Удаляет или анонимизирует аккаунты после срока purge_after';

    public function handle(): int
    {
        $deleted = 0;
        $anonymized = 0;
        $now = now();

        User::query()
            ->whereNotNull('purge_after')
            ->where('purge_after', '<=', $now)
            ->orderBy('id')
            ->chunkById(100, function ($users) use (&$deleted, &$anonymized): void {
                foreach ($users as $user) {
                    /** @var User $user */
                    $user->tokens()->delete();

                    if (Schema::hasTable('sessions')) {
                        DB::table('sessions')->where('user_id', $user->getKey())->delete();
                    }

                    EmailVerificationCode::where('email', $user->email)->delete();

                    if ($user->assessmentAttempts()->exists()) {
                        $user->forceFill([
                            'name' => 'Удалённый пользователь',
                            'email' => 'purged+'.$user->getKey().'@invalid.local',
                            'password' => Str::random(40),
                            'status' => User::STATUS_BLOCKED,
                            'direction_id' => null,
                            'email_verified_at' => null,
                            'remember_token' => null,
                            'deletion_requested_at' => null,
                            'purge_after' => null,
                            'is_protected' => false,
                        ])->save();

                        $anonymized++;

                        continue;
                    }

                    $user->forceDelete();
                    $deleted++;
                }
            });

        $this->info(
            "Очистка аккаунтов завершена: удалено {$deleted}, анонимизировано {$anonymized}."
        );

        return self::SUCCESS;
    }
}
