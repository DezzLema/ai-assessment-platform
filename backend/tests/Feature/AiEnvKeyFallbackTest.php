<?php

namespace Tests\Feature;

use App\Models\AiCredential;
use App\Models\User;
use App\Services\AiConfigService;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Routing\Middleware\ThrottleRequests;
use Illuminate\Support\Facades\Hash;
use Tests\TestCase;

// Ключ облачной модели задаётся только в .env (LLM_API_KEY), в админке его
// больше не вводят. Старые записи ai_credentials игнорируются, а эндпоинт
// смены ключа удалён и отвечает 404.
class AiEnvKeyFallbackTest extends TestCase
{
    use RefreshDatabase;

    // Троттлинг в тестах не нужен
    protected function setUp(): void
    {
        parent::setUp();

        $this->withoutMiddleware(ThrottleRequests::class);
    }

    // Ключ из env показывается как настроенный
    public function test_env_key_is_reported_when_configured(): void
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

    // Без ключа в env API сообщает, что ключа нет
    public function test_missing_env_key_is_reported_as_missing(): void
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

    // Ключ, сохранённый старой версией через админку, не используется
    public function test_legacy_admin_stored_key_is_ignored(): void
    {
        AiCredential::create(['provider' => 'llm', 'api_key' => 'sk-old-admin']);

        config(['services.llm.api_key' => 'sk-env-key']);
        $this->assertSame('sk-env-key', app(AiConfigService::class)->apiKey());

        config(['services.llm.api_key' => '']);
        $this->assertNull(app(AiConfigService::class)->apiKey());
    }

    // Эндпоинта смены ключа больше нет
    public function test_api_key_endpoint_is_removed(): void
    {
        $admin = $this->createAdmin();

        $this->actingAs($admin)
            ->putJson('/api/mobile/ai/api-key', ['api_key' => 'sk-admin-key'])
            ->assertNotFound();
    }

    // Администратор с известным паролем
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
