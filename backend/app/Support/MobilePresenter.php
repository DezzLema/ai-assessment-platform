<?php

namespace App\Support;

use App\Models\AiModel;
use App\Models\AiModelSetting;
use App\Models\Assessment;
use App\Models\AssessmentAttempt;
use App\Models\AttemptMessage;
use App\Models\Direction;
use App\Models\Material;
use App\Models\PromptTemplate;
use App\Models\Question;
use App\Models\Subject;
use App\Models\User;
use Illuminate\Support\Carbon;

/**
 * Единое представление сущностей для Android и веб-админки.
 * Ключи — camelCase, ID — публичные UUID (external_id), даты — ISO-8601 UTC.
 */
class MobilePresenter
{
    public static function user(User $user): array
    {
        $user->loadMissing('direction');

        return [
            'id' => $user->external_id,
            'email' => $user->email,
            'fullName' => $user->name,
            'role' => $user->mobileRole(),
            'status' => $user->status,
            'directionId' => $user->direction?->external_id,
            'direction' => $user->direction ? self::direction($user->direction) : null,
            'emailVerified' => $user->email_verified_at !== null,
            'isProtected' => (bool) $user->is_protected,
            'createdAt' => self::date($user->created_at),
            'updatedAt' => self::date($user->updated_at),
            'deletedAt' => self::date($user->deleted_at),
        ];
    }

    public static function direction(Direction $direction): array
    {
        return [
            'id' => $direction->external_id,
            'code' => $direction->code,
            'title' => $direction->name,
            'sortOrder' => (int) $direction->sort_order,
            'isActive' => (bool) $direction->is_active,
        ];
    }

    /**
     * @param  bool  $withQuestions  для банка вопросов в админке
     */
    public static function subject(Subject $subject, bool $withQuestions = false): array
    {
        $data = [
            'id' => $subject->external_id,
            'assessmentId' => $subject->assessment_external_id,
            'code' => $subject->code,
            'title' => $subject->name,
            'description' => $subject->description,
            'isActive' => (bool) $subject->is_active,
            'status' => $subject->status,
            'maxAttempts' => $subject->max_attempts,
            'availableFrom' => self::date($subject->available_from),
            'availableUntil' => self::date($subject->available_until),
            'durationMinutes' => (int) $subject->duration_minutes,
            'questionsCount' => (int) $subject->questions_count,
            'timezone' => $subject->timezone,
            'passingScore' => (float) $subject->passing_score,
            'shuffleQuestions' => (bool) $subject->shuffle_questions,
            'showResultsImmediately' => (bool) $subject->show_results_immediately,
            'questionsTotal' => $subject->questions()->whereNull('deleted_at')->count(),
            'assessments' => self::subjectAssessments($subject),
            'createdAt' => self::date($subject->created_at),
            'updatedAt' => self::date($subject->updated_at),
            'deletedAt' => self::date($subject->deleted_at),
        ];

        if ($withQuestions) {
            $data['questions'] = $subject->questions()
                ->whereNull('deleted_at')
                ->with('points')
                ->orderBy('id')
                ->get()
                ->map(fn (Question $question): array => self::question($question))
                ->all();
        }

        return $data;
    }

    /**
     * Тесты предмета: тест по умолчанию всегда первым.
     *
     * @return array<int, array<string, mixed>>
     */
    private static function subjectAssessments(Subject $subject): array
    {
        $assessments = $subject->relationLoaded('assessments')
            ? $subject->assessments->sortByDesc('is_default')->values()
            : $subject->assessments()->orderByDesc('is_default')->orderBy('id')->get();

        if ($assessments->isEmpty() && $subject->deleted_at === null) {
            // Страховка: у живого предмета всегда есть тест по умолчанию.
            $subject->ensureDefaultAssessment();
            $assessments = $subject->assessments()
                ->orderByDesc('is_default')
                ->orderBy('id')
                ->get();
        }

        return $assessments
            ->map(fn (Assessment $assessment): array => self::assessment($assessment))
            ->all();
    }

    /**
     * Тест (assessment) в том же camelCase-формате, что и остальные сущности.
     */
    public static function assessment(Assessment $assessment): array
    {
        $questionsTotal = $assessment->bank_questions_total
            ?? $assessment->questions()->whereNull('deleted_at')->count();
        $materialsTotal = $assessment->bank_materials_total
            ?? $assessment->materials()->whereNull('deleted_at')->count();

        return [
            'id' => $assessment->external_id,
            'subjectId' => $assessment->subject?->external_id
                ?? $assessment->subject()->value('external_id'),
            'name' => $assessment->name,
            'description' => $assessment->description,
            'isDefault' => (bool) $assessment->is_default,
            'code' => $assessment->code,
            'status' => $assessment->status,
            'availableFrom' => self::date($assessment->available_from),
            'availableUntil' => self::date($assessment->available_until),
            'durationMinutes' => (int) $assessment->duration_minutes,
            'questionsCount' => (int) $assessment->questions_count,
            'timezone' => $assessment->timezone,
            'passingScore' => (float) $assessment->passing_score,
            'maxAttempts' => $assessment->max_attempts,
            'shuffleQuestions' => (bool) $assessment->shuffle_questions,
            'showResultsImmediately' => (bool) $assessment->show_results_immediately,
            'questionsTotal' => (int) $questionsTotal,
            'materialsTotal' => (int) $materialsTotal,
            'createdBy' => $assessment->created_by,
            'publishedAt' => self::date($assessment->published_at),
            'createdAt' => self::date($assessment->created_at),
            'updatedAt' => self::date($assessment->updated_at),
        ];
    }

    public static function question(Question $question): array
    {
        return [
            'id' => $question->external_id,
            'subjectId' => $question->subject?->external_id,
            'text' => $question->text,
            'type' => $question->type,
            'maxScore' => (float) $question->max_score,
            'explanation' => $question->explanation,
            'isGenerated' => (bool) $question->is_generated,
            'generationModelCode' => $question->generation_model_code,
            'promptCode' => $question->prompt_code,
            'status' => $question->status,
            'version' => (int) $question->version,
            'points' => $question->points->map(fn ($point): array => [
                'position' => (int) $point->position,
                'text' => $point->text,
                'quote' => $point->quote,
                'weight' => (float) $point->weight,
            ])->all(),
            'createdAt' => self::date($question->created_at),
            'updatedAt' => self::date($question->updated_at),
        ];
    }

    public static function material(Material $material): array
    {
        return [
            'id' => $material->external_id,
            'subjectId' => $material->subject?->external_id,
            'assessmentId' => $material->assessment?->external_id,
            'originalName' => $material->original_name,
            'mimeType' => $material->mime_type,
            'sizeBytes' => (int) $material->size_bytes,
            'checksumSha256' => $material->checksum_sha256,
            'status' => $material->status,
            'createdAt' => self::date($material->created_at),
            'downloadUrl' => route('mobile.materials.download', [
                'materialExternalId' => $material->external_id,
            ]),
        ];
    }

    public static function attempt(AssessmentAttempt $attempt, bool $withMessages = false): array
    {
        $attempt->loadMissing(['subject', 'user', 'assessment']);

        $data = [
            'id' => $attempt->external_id,
            'userId' => $attempt->user?->external_id,
            'userName' => $attempt->user?->name,
            'userEmail' => $attempt->user?->email,
            'subjectId' => $attempt->subject?->external_id,
            'subjectTitle' => $attempt->subject?->name,
            'assessmentId' => $attempt->assessment?->external_id,
            'assessmentTitle' => $attempt->assessment?->name,
            'attemptNumber' => (int) $attempt->attempt_number,
            'status' => $attempt->status,
            'startedAt' => self::date($attempt->started_at),
            'expiresAt' => self::date($attempt->expires_at),
            'submittedAt' => self::date($attempt->submitted_at),
            'finishedAt' => self::date($attempt->finished_at),
            'durationSeconds' => $attempt->duration_seconds,
            'earnedPoints' => $attempt->earned_points,
            'maxPoints' => $attempt->max_points,
            'percent' => $attempt->percent,
            'gradeCode' => $attempt->grade_code,
            'needsReview' => (bool) $attempt->needs_review,
            'source' => $attempt->source,
            'result' => $attempt->result,
        ];

        if ($withMessages) {
            $data['messages'] = $attempt->messages
                ->map(fn (AttemptMessage $message): array => self::message($message))
                ->all();
        }

        return $data;
    }

    public static function message(AttemptMessage $message): array
    {
        return [
            'id' => $message->external_id,
            'sequence' => (int) $message->sequence,
            'role' => $message->role,
            'messageType' => $message->message_type,
            'questionId' => $message->question_external_id,
            'content' => $message->content,
            'contentFormat' => $message->content_format,
            'metadata' => $message->metadata,
            'createdAt' => self::date($message->created_at),
        ];
    }

    public static function aiModel(AiModel $model): array
    {
        return [
            'id' => $model->code,
            'code' => $model->code,
            'provider' => $model->provider,
            'modelKey' => $model->model_key,
            'displayName' => $model->display_name,
            'capabilities' => $model->capabilities,
            'defaultParameters' => $model->default_parameters,
            'isActive' => (bool) $model->is_active,
        ];
    }

    public static function aiSetting(AiModelSetting $setting): array
    {
        return [
            'purpose' => $setting->purpose,
            'modelCode' => $setting->model_code,
            'parameters' => $setting->parameters,
        ];
    }

    public static function promptTemplate(PromptTemplate $template): array
    {
        $active = $template->versions()->where('is_active', true)->first();

        return [
            'code' => $template->code,
            'purpose' => $template->purpose,
            'title' => $template->title,
            'description' => $template->description,
            'isActive' => (bool) $template->is_active,
            'version' => $active?->version,
            'body' => $active?->body,
            'variables' => $active?->variables,
        ];
    }

    public static function date(mixed $date): ?string
    {
        if ($date === null) {
            return null;
        }

        if ($date instanceof \DateTimeInterface) {
            return Carbon::instance($date)->toIso8601ZuluString();
        }

        return (string) $date;
    }
}
