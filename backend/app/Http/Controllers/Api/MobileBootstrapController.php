<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Controller;
use App\Models\Direction;
use App\Models\Subject;
use App\Models\User;
use App\Services\AiConfigService;
use App\Support\MobilePresenter;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;

/**
 * Снимок данных для Android: справочники, предметы, банк вопросов и
 * (только для администраторов) настройки ИИ. Один запрос — один атомарный кэш.
 */
class MobileBootstrapController extends Controller
{
    /**
     * Справочник направлений для экрана регистрации. Публичный: до входа
     * клиент не может прочитать bootstrap, а `direction_id` в мобильном API —
     * это UUID, а не целочисленный id веб-маршрута `/api/directions`.
     */
    public function directions(): JsonResponse
    {
        $directions = Direction::query()
            ->where('is_active', true)
            ->orderBy('sort_order')
            ->orderBy('name')
            ->get();

        return response()->json([
            'data' => $directions
                ->map(fn (Direction $direction): array => MobilePresenter::direction($direction))
                ->all(),
        ]);
    }

    public function __invoke(Request $request, AiConfigService $aiConfig): JsonResponse
    {
        /** @var User $user */
        $user = $request->user();
        $manager = $user->isManager();

        $subjects = Subject::query()
            ->whereNull('deleted_at')
            ->when(! $manager, function ($query): void {
                $query->where('is_active', true)
                    ->where('status', 'published');
            })
            ->with([
                'questions' => fn ($query) => $query
                    ->whereNull('deleted_at')
                    ->where('status', 'active')
                    ->with('points'),
            ])
            ->orderBy('name')
            ->get();

        $directions = Direction::query()
            ->where('is_active', true)
            ->orderBy('sort_order')
            ->orderBy('name')
            ->get();

        return response()->json([
            'data' => [
                'serverTime' => now()->toIso8601ZuluString(),
                'user' => MobilePresenter::user($user),
                'directions' => $directions
                    ->map(fn (Direction $direction): array => MobilePresenter::direction($direction))
                    ->all(),
                'subjects' => $subjects
                    ->map(fn (Subject $subject): array => MobilePresenter::subject($subject, true))
                    ->all(),
                // Настройки ИИ — администраторский раздел. Преподаватель
                // получает null, но остальные данные bootstrap не меняются.
                'ai' => $user->isAdmin() ? $aiConfig->payload() : null,
            ],
        ]);
    }
}
