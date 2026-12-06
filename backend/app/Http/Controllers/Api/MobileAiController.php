<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Controller;
use App\Models\PromptTemplate;
use App\Services\AiConfigService;
use App\Support\AuditLogger;
use App\Support\MobilePresenter;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;

class MobileAiController extends Controller
{
    public function index(Request $request, AiConfigService $aiConfig): JsonResponse
    {
        $this->ensureManager($request);

        return response()->json(['data' => $aiConfig->payload()]);
    }

    public function updateSetting(
        Request $request,
        AiConfigService $aiConfig,
        AuditLogger $audit
    ): JsonResponse {
        $this->ensureManager($request);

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

    public function savePrompt(
        Request $request,
        string $code,
        AiConfigService $aiConfig,
        AuditLogger $audit
    ): JsonResponse {
        $this->ensureManager($request);

        $validated = $request->validate([
            'body' => ['required', 'string', 'max:200000'],
            'title' => ['nullable', 'string', 'max:150'],
            'purpose' => ['nullable', 'in:generation,evaluation,other'],
        ]);

        $template = $aiConfig->savePrompt(
            $code,
            $validated['body'],
            $validated['title'] ?? null,
            $validated['purpose'] ?? null,
            $request->user()
        );

        $audit->log(
            $request->user(),
            'mobile.ai.prompt_saved',
            'prompt',
            $code,
            null,
            ['code' => $code, 'version' => $template->activeVersion()?->version],
            $request
        );

        return response()->json(['data' => MobilePresenter::promptTemplate($template->refresh())], 201);
    }

    public function promptVersions(Request $request, string $code): JsonResponse
    {
        $this->ensureManager($request);

        $template = PromptTemplate::where('code', $code)->firstOrFail();

        return response()->json([
            'data' => $template->versions()
                ->get()
                ->map(fn ($version): array => [
                    'version' => $version->version,
                    'body' => $version->body,
                    'isActive' => (bool) $version->is_active,
                    'createdAt' => MobilePresenter::date($version->created_at),
                ])
                ->all(),
        ]);
    }

    private function ensureManager(Request $request): void
    {
        abort_unless($request->user()?->isManager(), 403);
    }
}
