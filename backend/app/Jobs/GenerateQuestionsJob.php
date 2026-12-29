<?php

namespace App\Jobs;

use App\Models\GenerationJob;
use App\Services\QuestionGenerationService;
use Illuminate\Contracts\Queue\ShouldQueue;
use Illuminate\Foundation\Queue\Queueable;
use Throwable;

/**
 * Фоновая генерация вопросов: крутится в контейнере worker, поэтому
 * закрытие приложения её не прерывает.
 */
class GenerateQuestionsJob implements ShouldQueue
{
    use Queueable;

    /** Генерация длинная — один заход, но с большим таймаутом. */
    public int $tries = 1;

    public int $timeout = 1800;

    public function __construct(public string $jobExternalId) {}

    // Запускает генерацию, при ошибке пишет её в задачу.
    public function handle(QuestionGenerationService $service): void
    {
        $job = GenerationJob::where('external_id', $this->jobExternalId)->first();

        if ($job === null || $job->isFinished()) {
            return;
        }

        try {
            $service->runJob($job);
        } catch (Throwable $exception) {
            $job->forceFill([
                'status' => GenerationJob::STATUS_FAILED,
                'error' => mb_substr($exception->getMessage(), 0, 900),
            ])->save();

            throw $exception;
        }
    }

    // Страховка на случай падения воркера: закрываем задачу как failed.
    public function failed(?Throwable $exception): void
    {
        GenerationJob::where('external_id', $this->jobExternalId)
            ->whereNotIn('status', [GenerationJob::STATUS_DONE])
            ->update([
                'status' => GenerationJob::STATUS_FAILED,
                'error' => mb_substr(
                    $exception?->getMessage() ?? 'Задача генерации завершилась ошибкой.',
                    0,
                    900
                ),
                'updated_at' => now(),
            ]);
    }
}
