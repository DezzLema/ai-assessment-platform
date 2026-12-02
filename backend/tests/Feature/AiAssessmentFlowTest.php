<?php

namespace Tests\Feature;

use App\Models\MaterialChunk;
use App\Models\Subject;
use App\Models\User;
use App\Services\AiAgentClient;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

class AiAssessmentFlowTest extends TestCase
{
    use RefreshDatabase;

    public function test_attempt_start_generates_and_stores_question_from_material(): void
    {
        $user = User::factory()->create();
        $subject = Subject::create([
            'name' => 'Биология',
            'is_active' => true,
        ]);

        MaterialChunk::create([
            'subject_id' => $subject->id,
            'chunk_index' => 0,
            'text' => 'Учебный фрагмент о фотосинтезе.',
            'eligible' => true,
        ]);

        $question = [
            'question' => 'Что происходит при фотосинтезе?',
            'points' => [
                [
                    'id' => 1,
                    'text' => 'Растения преобразуют энергию света.',
                    'quote' => 'Растения преобразуют энергию света.',
                ],
                [
                    'id' => 2,
                    'text' => 'Процесс происходит в хлоропластах.',
                    'quote' => 'Процесс происходит в хлоропластах.',
                ],
            ],
        ];

        $this->mock(AiAgentClient::class, function ($mock) use ($question): void {
            $mock->shouldReceive('generateQuestion')
                ->once()
                ->with([
                    'chunk' => 'Учебный фрагмент о фотосинтезе.',
                    'existing' => [],
                ])
                ->andReturn([
                    'data' => [
                        'status' => 'generated',
                        'question' => $question,
                    ],
                ]);
        });

        $response = $this->actingAs($user)
            ->postJson("/api/subjects/{$subject->id}/attempts");

        $response
            ->assertCreated()
            ->assertJsonPath('data.status', 'in_progress')
            ->assertJsonPath('data.messages.0.role', 'assistant')
            ->assertJsonPath(
                'data.messages.0.content',
                'Что происходит при фотосинтезе?'
            )
            ->assertJsonPath(
                'data.messages.0.metadata.question.question',
                'Что происходит при фотосинтезе?'
            );

        $attemptId = $response->json('data.id');

        $this->assertDatabaseHas('assessment_attempts', [
            'id' => $attemptId,
            'user_id' => $user->id,
            'subject_id' => $subject->id,
            'status' => 'in_progress',
        ]);
    }

    public function test_attempt_start_fails_if_no_eligible_material_chunk_exists(): void
    {
        $user = User::factory()->create();
        $subject = Subject::create([
            'name' => 'Предмет без подходящего материала',
            'is_active' => true,
        ]);

        MaterialChunk::create([
            'subject_id' => $subject->id,
            'chunk_index' => 0,
            'text' => 'Служебный фрагмент.',
            'eligible' => false,
            'skip_reason' => 'слишком короткий',
        ]);

        $response = $this->actingAs($user)
            ->postJson("/api/subjects/{$subject->id}/attempts");

        $response->assertUnprocessable();

        $this->assertDatabaseCount('assessment_attempts', 0);
    }

    public function test_answer_is_graded_and_saved_to_attempt_result(): void
    {
        $user = User::factory()->create();
        $subject = Subject::create([
            'name' => 'Биология',
            'is_active' => true,
        ]);

        $attempt = $user->assessmentAttempts()->create([
            'subject_id' => $subject->id,
            'status' => 'in_progress',
            'started_at' => now(),
        ]);

        $question = [
            'question' => 'Что происходит при фотосинтезе?',
            'points' => [
                [
                    'id' => 1,
                    'text' => 'Растения преобразуют энергию света.',
                    'quote' => 'Растения преобразуют энергию света.',
                ],
                [
                    'id' => 2,
                    'text' => 'Процесс происходит в хлоропластах.',
                    'quote' => 'Процесс происходит в хлоропластах.',
                ],
            ],
        ];

        $attempt->messages()->create([
            'role' => 'assistant',
            'content' => $question['question'],
            'metadata' => [
                'question' => $question,
            ],
        ]);

        $grade = [
            'score' => 1.0,
            'points' => [
                ['id' => 1, 'status' => 'full', 'evidence' => 'энергию света'],
                ['id' => 2, 'status' => 'full', 'evidence' => 'в хлоропластах'],
            ],
            'comment' => 'Ответ верный.',
            'outside_material' => false,
            'needs_review' => false,
            'reasons' => [],
        ];

        $this->mock(AiAgentClient::class, function ($mock) use ($question, $grade): void {
            $mock->shouldReceive('gradeAnswer')
                ->once()
                ->with([
                    'question' => $question,
                    'answer' => 'Растения преобразуют энергию света в хлоропластах.',
                ])
                ->andReturn([
                    'data' => $grade,
                ]);
        });

        $this->actingAs($user)
            ->postJson("/api/attempts/{$attempt->id}/messages", [
                'content' => 'Растения преобразуют энергию света в хлоропластах.',
            ])
            ->assertCreated()
            ->assertJsonPath('data.role', 'user')
            ->assertJsonPath('assistant_message.role', 'assistant')
            ->assertJsonPath('assistant_message.content', 'Ответ верный.')
            ->assertJsonPath('result.score', 1);

        $attempt->refresh();

        $this->assertSame('completed', $attempt->status);
        $this->assertNotNull($attempt->completed_at);
        $this->assertSame(1.0, (float) $attempt->result['score']);
        $this->assertCount(3, $attempt->messages);
    }

    public function test_user_cannot_submit_a_second_answer_to_ai_question(): void
    {
        $user = User::factory()->create();
        $subject = Subject::create(['name' => 'Биология']);

        $attempt = $user->assessmentAttempts()->create([
            'subject_id' => $subject->id,
            'status' => 'in_progress',
            'started_at' => now(),
        ]);

        $attempt->messages()->create([
            'role' => 'assistant',
            'content' => 'Что происходит?',
            'metadata' => [
                'question' => [
                    'question' => 'Что происходит?',
                    'points' => [],
                ],
            ],
        ]);

        $attempt->messages()->create([
            'role' => 'user',
            'content' => 'Первый ответ.',
        ]);

        $this->actingAs($user)
            ->postJson("/api/attempts/{$attempt->id}/messages", [
                'content' => 'Второй ответ.',
            ])
            ->assertUnprocessable();

        $this->assertCount(2, $attempt->fresh()->messages);
    }
}