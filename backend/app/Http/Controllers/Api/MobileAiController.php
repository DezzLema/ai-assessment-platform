<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Concerns\EnsuresRoles;
use App\Http\Controllers\Controller;
use App\Services\AiConfigService;
use App\Support\AuditLogger;
use App\Support\MobilePresenter;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;

/**
 * Настройки ИИ для мобильной админки.
 */
class MobileAiController extends Controller
{
    use EnsuresRoles;

    // Настройки ИИ: модели и выбранная под назначение.
    public function index(Request $request, AiConfigService $aiConfig): JsonResponse
    {
        // Раздел только для админа, преподавателям доступ закрыт.
        $this->ensureAdmin($request);

        return response()->json(['data' => $aiConfig->payload()]);
    }

    // Переключает модель под назначение и пишет запись в аудит.
    public function updateSetting(
        Request $request,
        AiConfigService $aiConfig,
        AuditLogger $audit
    ): JsonResponse {
        $this->ensureAdmin($request);

        $validated = $request->validate([
            'purpose' => ['required', 'in:generation,evaluation'],
            'model_code' => ['required', 'string', 'max:100'],
        ]);

        $setting = $aiConfig->setModel(
            $validated['purpose'],
            $validated['model_code'],
            $request->user()
        );

        $audit->log(
            $request->user(),
            'mobile.ai.model_selected',
            'ai_model',
            $validated['model_code'],
            null,
            ['purpose' => $validated['purpose']],
            $request
        );

        return response()->json(['data' => MobilePresenter::aiSetting($setting)]);
    }

}
