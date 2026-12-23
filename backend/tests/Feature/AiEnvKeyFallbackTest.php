<?php

namespace Tests\Feature;

use App\Models\User;
use App\Services\AiConfigService;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Routing\Middleware\ThrottleRequests;
use Illuminate\Support\Facades\Hash;
use Tests\TestCase;

/**
 * Ключ облачной модели можно задать в .env (LLM_API_KEY): после развёртывания
 * проект должен работать без ручных действий в админке. Ключ, сохранённый в
 * админке, имеет приоритет и перекрывает значение из окружения.
 */
class AiEnvKeyFallbackTest extends TestCase
{
    use RefreshDatabase;

    protected function setUp(): void
    {
        parent::setUp();

        $this->withoutMiddleware(ThrottleRequests::class);
    }

    public function test_env_key_is_reported_when_admin_key_is_absent(): void
    {
        config(['services.llm.api_key' => 'sk-env-key']);
        $admin = $this->createAdmin();

        $this->actingAs($admin)
            ->getJson('/api/mobile/ai')
            ->assertOk()
            ->assertJsonPath('data.hasApiKey', true)
            ->assertJsonPath('data.apiKeyHint', '••••-key');

        $this->assertSame('sk-env-key', app(AiConfigService::class)->apiKey());
    }

    public function test_admin_key_overrides_env_key_and_clearing_restores_it(): void
    {
        config(['services.llm.api_key' => 'sk-env-key']);
        $admin = $this->createAdmin();

        $this->actingAs($admin)
            ->putJson('/api/mobile/ai/api-key', ['api_key' => 'sk-admin-key'])
            ->assertOk();

        $this->assertSame('sk-admin-key', app(AiConfigService::class)->apiKey());

        // Пустое значение удаляет ключ из админки — снова действует ключ из .env.
        $this->actingAs($admin)
            ->putJson('/api/mobile/ai/api-key', ['api_key' => ''])
            ->assertOk();

        $this->assertSame('sk-env-key', app(AiConfigService::class)->apiKey());
    }

    public function test_no_key_anywhere_is_reported_as_missing(): void
    {
        config(['services.llm.api_key' => '']);
        $admin = $this->createAdmin();

        $this->actingAs($admin)
            ->getJson('/api/mobile/ai')
            ->assertOk()
            ->assertJsonPath('data.hasApiKey', false)
            ->assertJsonPath('data.apiKeyHint', null);

        $this->assertNull(app(AiConfigService::class)->apiKey());
    }

    private function createAdmin(): User
    {
        $user = User::factory()->create([
            'password' => Hash::make('secret-password'),
        ]);
        $user->forceFill([
            'role' => User::ROLE_ADMIN,
            'status' => User::STATUS_ACTIVE,
        ])->save();

        return $user->refresh();
    }
}
