<?php

namespace Tests\Feature;

use App\Models\Subject;
use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Str;
use Tests\TestCase;

class AssessmentAttemptTest extends TestCase
{
    use RefreshDatabase;

    // Попытка связана с пользователем, предметом и сообщениями
    public function test_user_attempt_and_messages_are_related(): void
    {
        $user = User::factory()->create();

        $subject = Subject::create([
            'name' => 'Тестовый предмет',
            'description' => 'Для проверки связей',
            'is_active' => true,
            'max_attempts' => null,
        ]);

        $attempt = $user->assessmentAttempts()->create([
            'subject_id' => $subject->id,
            'status' => 'in_progress',
            'started_at' => now(),
        ]);

        $attempt->messages()->create([
            'role' => 'user',
            'content' => 'Мой ответ',
        ]);

        $attempt->messages()->create([
            'role' => 'assistant',
            'content' => 'Ответ принят',
        ]);

        $this->assertSame($user->id, $attempt->fresh()->user->id);
        $this->assertSame($subject->id, $attempt->fresh()->subject->id);
        $this->assertCount(2, $attempt->messages);
        $this->assertSame(
            'Мой ответ',
            $attempt->messages()->where('role', 'user')->firstOrFail()->content
        );
    }

    // В каталоге только активные предметы
    public function test_authenticated_user_sees_only_active_subjects(): void
    {
        $user = User::factory()->create();

        Subject::create([
            'name' => 'Активный предмет',
            'is_active' => true,
        ]);

        Subject::create([
            'name' => 'Неактивный предмет',
            'is_active' => false,
        ]);

        $this->actingAs($user)
            ->getJson('/api/subjects')
            ->assertOk()
            ->assertJsonCount(1, 'data')
            ->assertJsonPath('data.0.name', 'Активный предмет');
    }

    // Архивный предмет не виден и не запускается
    public function test_archived_subject_is_hidden_from_catalog_and_cannot_be_started(): void
    {
        $user = User::factory()->create();

        $archived = Subject::create([
            'name' => 'Архивный предмет',
            'is_active' => true,
            'status' => 'archived',
        ]);

        // Архивный предмет пропадает у всех клиентов: и в вебе, и в мобильном bootstrap
        $this->actingAs($user)
            ->getJson('/api/subjects')
            ->assertOk()
            ->assertJsonCount(0, 'data');

        $this->actingAs($user)
            ->postJson("/api/subjects/{$archived->id}/attempts")
            ->assertNotFound();
    }

    // Запуск попытки создаёт вопросы из банка
    public function test_authenticated_user_can_start_attempt(): void
    {
        $user = User::factory()->create();

        $subject = Subject::create([
            'name' => 'Активный предмет',
            'is_active' => true,
            'status' => 'published',
            'questions_count' => 1,
            'shuffle_questions' => false,
        ]);

        $question = $subject->questions()->create([
            'external_id' => (string) Str::uuid(),
            'text' => 'Что такое первичный ключ?',
            'status' => 'active',
            'max_score' => 1,
        ]);

        $question->points()->create([
            'position' => 1,
            'text' => 'Уникально идентифицирует строку таблицы',
            'weight' => 1,
        ]);

        $response = $this->actingAs($user)
            ->postJson("/api/subjects/{$subject->id}/attempts");

        $response
            ->assertCreated()
            ->assertJsonPath('data.subjectId', $subject->external_id)
            ->assertJsonPath('data.userId', $user->external_id)
            ->assertJsonPath('data.status', 'in_progress')
            ->assertJsonPath('data.questionsCount', 1)
            ->assertJsonPath('data.questions.0.text', 'Что такое первичный ключ?');

        $this->assertDatabaseHas('assessment_attempts', [
            'user_id' => $user->id,
            'subject_id' => $subject->id,
            'status' => 'in_progress',
        ]);
        $this->assertDatabaseCount('attempt_questions', 1);
    }

    // Студент видит только свои попытки
    public function test_user_sees_only_their_own_attempts(): void
    {
        $firstUser = User::factory()->create();
        $secondUser = User::factory()->create();

        $subject = Subject::create([
            'name' => 'Тестовый предмет',
            'is_active' => true,
        ]);

        $ownAttempt = $firstUser->assessmentAttempts()->create([
            'subject_id' => $subject->id,
            'status' => 'in_progress',
            'started_at' => now(),
        ]);

        $secondUser->assessmentAttempts()->create([
            'subject_id' => $subject->id,
            'status' => 'in_progress',
            'started_at' => now(),
        ]);

        $this->actingAs($firstUser)
            ->getJson('/api/attempts')
            ->assertOk()
            ->assertJsonCount(1, 'data')
            ->assertJsonPath('data.0.id', $ownAttempt->id);
    }

    // Админ и преподаватель видят все попытки
    public function test_admin_and_staff_can_list_all_attempts(): void
    {
        $owner = User::factory()->create();
        $otherUser = User::factory()->create();
        $admin = User::factory()->create();
        $staff = User::factory()->create();

        $admin->forceFill(['role' => User::ROLE_ADMIN])->save();
        $staff->forceFill(['role' => User::ROLE_STAFF])->save();

        $subject = Subject::create(['name' => 'Тестовый предмет']);

        $owner->assessmentAttempts()->create([
            'subject_id' => $subject->id,
            'status' => 'completed',
            'started_at' => now(),
            'result' => ['score' => 80],
        ]);

        $otherUser->assessmentAttempts()->create([
            'subject_id' => $subject->id,
            'status' => 'completed',
            'started_at' => now()->subMinute(),
            'result' => ['score' => 65],
        ]);

        foreach ([$admin, $staff] as $manager) {
            $this->actingAs($manager)
                ->getJson('/api/attempts')
                ->assertOk()
                ->assertJsonCount(2, 'data')
                ->assertJsonFragment([
                    'id' => $owner->id,
                    'email' => $owner->email,
                ]);
        }
    }

    // Преподаватель смотрит чужую попытку с результатом
    public function test_staff_can_view_another_users_attempt_and_result(): void
    {
        $owner = User::factory()->create();
        $staff = User::factory()->create();
        $staff->forceFill(['role' => User::ROLE_STAFF])->save();

        $subject = Subject::create(['name' => 'Тестовый предмет']);

        $attempt = $owner->assessmentAttempts()->create([
            'subject_id' => $subject->id,
            'status' => 'completed',
            'started_at' => now(),
            'result' => ['score' => 80],
        ]);

        $this->actingAs($staff)
            ->getJson("/api/attempts/{$attempt->id}")
            ->assertOk()
            ->assertJsonPath('data.id', $attempt->external_id)
            ->assertJsonPath('data.result.score', 80)
            ->assertJsonPath('data.user.email', $owner->email);
    }

    // Сообщения своей попытки доступны
    public function test_user_can_view_messages_in_their_attempt(): void
    {
        $user = User::factory()->create();
        $subject = Subject::create(['name' => 'Тестовый предмет']);

        $attempt = $user->assessmentAttempts()->create([
            'subject_id' => $subject->id,
            'status' => 'in_progress',
            'started_at' => now(),
        ]);

        $attempt->messages()->create([
            'role' => 'user',
            'content' => 'Мой ответ',
        ]);

        $this->actingAs($user)
            ->getJson("/api/attempts/{$attempt->id}")
            ->assertOk()
            ->assertJsonPath('data.id', $attempt->external_id)
            ->assertJsonPath('data.messages.0.content', 'Мой ответ');
    }

    // Чужая попытка отвечает 404
    public function test_user_cannot_access_another_users_attempt(): void
    {
        $owner = User::factory()->create();
        $otherUser = User::factory()->create();
        $subject = Subject::create(['name' => 'Тестовый предмет']);

        $attempt = $owner->assessmentAttempts()->create([
            'subject_id' => $subject->id,
            'status' => 'in_progress',
            'started_at' => now(),
        ]);

        $this->actingAs($otherUser)
            ->getJson("/api/attempts/{$attempt->id}")
            ->assertNotFound();

        $this->actingAs($otherUser)
            ->postJson("/api/attempts/{$attempt->id}/messages", [
                'content' => 'Чужое сообщение',
            ])
            ->assertNotFound();
    }

    // Сообщение добавляется в начатую попытку
    public function test_user_can_add_a_message_to_an_in_progress_attempt(): void
    {
        $user = User::factory()->create();
        $subject = Subject::create(['name' => 'Тестовый предмет']);

        $attempt = $user->assessmentAttempts()->create([
            'subject_id' => $subject->id,
            'status' => 'in_progress',
            'started_at' => now(),
        ]);

        $this->actingAs($user)
            ->postJson("/api/attempts/{$attempt->id}/messages", [
                'content' => 'Мой ответ',
                'role' => 'assistant',
            ])
            ->assertCreated()
            ->assertJsonPath('data.role', 'user')
            ->assertJsonPath('data.content', 'Мой ответ');

        $this->assertDatabaseHas('attempt_messages', [
            'assessment_attempt_id' => $attempt->id,
            'role' => 'user',
            'content' => 'Мой ответ',
        ]);
    }

    // Завершить попытку можно один раз
    public function test_user_can_complete_an_attempt_only_once(): void
    {
        $user = User::factory()->create();
        $subject = Subject::create(['name' => 'Тестовый предмет']);

        $attempt = $user->assessmentAttempts()->create([
            'subject_id' => $subject->id,
            'status' => 'in_progress',
            'started_at' => now(),
        ]);

        $this->actingAs($user)
            ->postJson("/api/attempts/{$attempt->id}/complete")
            ->assertOk()
            ->assertJsonPath('data.status', 'graded');

        $this->assertNotNull($attempt->fresh()->completed_at);

        $this->actingAs($user)
            ->postJson("/api/attempts/{$attempt->id}/complete")
            ->assertUnprocessable();
    }

    // После завершения сообщения не принимаются
    public function test_cannot_add_message_after_attempt_is_completed(): void
    {
        $user = User::factory()->create();
        $subject = Subject::create(['name' => 'Тестовый предмет']);

        $attempt = $user->assessmentAttempts()->create([
            'subject_id' => $subject->id,
            'status' => 'completed',
            'started_at' => now(),
            'completed_at' => now(),
        ]);

        $this->actingAs($user)
            ->postJson("/api/attempts/{$attempt->id}/messages", [
                'content' => 'Поздний ответ',
            ])
            ->assertUnprocessable();
    }
}
