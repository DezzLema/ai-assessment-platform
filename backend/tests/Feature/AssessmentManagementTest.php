<?php

namespace Tests\Feature;

use App\Models\Assessment;
use App\Models\Subject;
use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * Удаление теста из веб-админки.
 *
 * Тест удаляется вместе с содержимым, включая попытки студентов: админка
 * предупреждает об этом в подтверждении, а тест по умолчанию не удаляется.
 */
class AssessmentManagementTest extends TestCase
{
    use RefreshDatabase;

    public function test_admin_deletes_assessment_with_attempts_and_their_results(): void
    {
        $admin = $this->createUserWithRole(User::ROLE_ADMIN);
        $student = User::factory()->create();

        $subject = Subject::create([
            'name' => 'Предмет с попытками',
            'is_active' => true,
        ]);

        $assessment = Assessment::create([
            'subject_id' => $subject->id,
            'name' => 'Тест с попытками',
            'is_default' => false,
        ]);

        $attempt = $student->assessmentAttempts()->create([
            'subject_id' => $subject->id,
            'assessment_id' => $assessment->id,
            'status' => 'graded',
            'started_at' => now()->subHour(),
            'completed_at' => now(),
            'percent' => 75,
            'grade_code' => '4',
        ]);

        $this->actingAs($admin)
            ->deleteJson("/api/admin/assessments/{$assessment->external_id}")
            ->assertOk()
            ->assertJsonPath('archived', false)
            ->assertJsonPath('message', 'Тест удалён.');

        // Тест удалён (soft delete), попытка и её результат — тоже.
        $this->assertSoftDeleted('assessments', ['id' => $assessment->id]);
        $this->assertDatabaseMissing('assessment_attempts', ['id' => $attempt->id]);
    }

    public function test_admin_deletes_assessment_without_attempts(): void
    {
        $admin = $this->createUserWithRole(User::ROLE_ADMIN);

        $subject = Subject::create([
            'name' => 'Предмет без попыток',
            'is_active' => true,
        ]);

        $assessment = Assessment::create([
            'subject_id' => $subject->id,
            'name' => 'Тест без попыток',
            'is_default' => false,
        ]);

        $this->actingAs($admin)
            ->deleteJson("/api/admin/assessments/{$assessment->external_id}")
            ->assertOk()
            ->assertJsonPath('archived', false);

        $this->assertSoftDeleted('assessments', ['id' => $assessment->id]);
    }

    public function test_admin_cannot_delete_default_assessment(): void
    {
        $admin = $this->createUserWithRole(User::ROLE_ADMIN);

        $subject = Subject::create([
            'name' => 'Предмет с тестом по умолчанию',
            'is_active' => true,
        ]);

        $assessment = Assessment::create([
            'subject_id' => $subject->id,
            'name' => 'Тест по умолчанию',
            'is_default' => true,
        ]);

        $this->actingAs($admin)
            ->deleteJson("/api/admin/assessments/{$assessment->external_id}")
            ->assertUnprocessable();

        $this->assertDatabaseHas('assessments', [
            'id' => $assessment->id,
            'is_default' => true,
            'status' => Assessment::STATUS_PUBLISHED,
            'deleted_at' => null,
        ]);
    }

    private function createUserWithRole(string $role): User
    {
        $user = User::factory()->create();
        $user->forceFill(['role' => $role])->save();

        return $user;
    }
}
