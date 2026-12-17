<?php

namespace Tests\Feature;

use App\Models\AiModel;
use App\Models\AiModelSetting;
use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Routing\Middleware\ThrottleRequests;
use Illuminate\Support\Facades\Hash;
use Tests\TestCase;

/**
 * Раздел ИИ — администраторская настройка. Преподаватель (staff) не должен
 * ни открывать его, ни менять выбранные модели и ключ.
 */
class AiSectionAccessTest extends TestCase
{
    use RefreshDatabase;

    protected function setUp(): void
    {
        parent::setUp();

        $this->withoutMiddleware(ThrottleRequests::class);
    }

    public function test_staff_cannot_read_ai_section(): void
    {
        $staff = $this->createUser('teacher');

        $this->actingAs($staff)
            ->getJson('/api/mobile/ai')
            ->assertForbidden();
    }

    public function test_staff_cannot_change_ai_setting(): void
    {
        $staff = $this->createUser('teacher');
        $this->seedAiModelsForTest();

        $this->actingAs($staff)
            ->patchJson('/api/mobile/ai/settings', [
                'purpose' => 'generation',
                'model_code' => 'cloud-generator',
            ])
            ->assertForbidden();
    }

    public function test_staff_cannot_change_ai_api_key(): void
    {
        $staff = $this->createUser('teacher');

        $this->actingAs($staff)
            ->putJson('/api/mobile/ai/api-key', ['api_key' => 'sk-staff'])
            ->assertForbidden();
    }

    public function test_guest_cannot_read_ai_section(): void
    {
        $this->getJson('/api/mobile/ai')->assertUnauthorized();
    }

    public function test_admin_can_read_and_update_ai_section(): void
    {
        $admin = $this->createUser('admin');
        $this->seedAiModelsForTest();

        $this->actingAs($admin)
            ->getJson('/api/mobile/ai')
            ->assertOk()
            ->assertJsonStructure(['data' => ['models', 'settings']]);

        $this->actingAs($admin)
            ->patchJson('/api/mobile/ai/settings', [
                'purpose' => 'generation',
                'model_code' => 'cloud-generator',
            ])
            ->assertOk()
            ->assertJsonPath('data.purpose', 'generation')
            ->assertJsonPath('data.modelCode', 'cloud-generator');
    }

    public function test_bootstrap_hides_ai_from_staff_but_keeps_shared_data(): void
    {
        $staff = $this->createUser('teacher');
        $this->seedAiModelsForTest();

        $response = $this->actingAs($staff)->getJson('/api/mobile/bootstrap')->assertOk();

        $this->assertNull($response->json('data.ai'));
        $this->assertIsArray($response->json('data.directions'));
    }

    public function test_bootstrap_returns_ai_for_admin(): void
    {
        $admin = $this->createUser('admin');
        $this->seedAiModelsForTest();

        $response = $this->actingAs($admin)->getJson('/api/mobile/bootstrap')->assertOk();

        $this->assertIsArray($response->json('data.ai'));
        $this->assertArrayHasKey('models', $response->json('data.ai'));
    }

    private function createUser(string $mobileRole): User
    {
        $user = User::factory()->create([
            'password' => Hash::make('secret-password'),
        ]);
        $user->forceFill([
            'role' => User::roleFromMobile($mobileRole),
            'status' => User::STATUS_ACTIVE,
        ])->save();

        return $user->refresh();
    }

    private function seedAiModelsForTest(): void
    {
        foreach (['cloud-generator' => 'generation', 'cloud-evaluator' => 'evaluation'] as $code => $purpose) {
            AiModel::create([
                'code' => $code,
                'provider' => 'internal',
                'model_key' => 'qwen3.7-plus',
                'display_name' => $code,
                'capabilities' => [$purpose => true],
                'default_parameters' => [],
                'is_active' => true,
            ]);
        }

        AiModelSetting::create([
            'purpose' => 'evaluation',
            'model_code' => 'cloud-evaluator',
            'parameters' => [],
            'is_active' => true,
        ]);
    }
}
