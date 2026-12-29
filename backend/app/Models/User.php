<?php

namespace App\Models;

use App\Models\Concerns\HasExternalId;
use Database\Factories\UserFactory;
use Illuminate\Database\Eloquent\Factories\HasFactory;
use Illuminate\Database\Eloquent\Relations\BelongsTo;
use Illuminate\Database\Eloquent\Relations\HasMany;
use Illuminate\Foundation\Auth\User as Authenticatable;
use Illuminate\Notifications\Notifiable;
use Illuminate\Support\Str;
use Laravel\Sanctum\HasApiTokens;

class User extends Authenticatable
{
    /** @use HasFactory<UserFactory> */
    use HasApiTokens, HasFactory, HasExternalId, Notifiable;

    public const ROLE_USER = 'user';

    public const ROLE_STAFF = 'staff';

    public const ROLE_ADMIN = 'admin';

    public const STATUS_ACTIVE = 'active';

    public const STATUS_BLOCKED = 'blocked';

    /**
     * @var list<string>
     */
    protected $fillable = [
        'external_id',
        'name',
        'email',
        'password',
        'direction_id',
        'personal_data_consent_at',
    ];

    /**
     * @var list<string>
     */
    protected $hidden = [
        'password',
        'remember_token',
    ];

    /**
     * @return array<string, string>
     */
    protected function casts(): array
    {
        return [
            'email_verified_at' => 'datetime',
            'personal_data_consent_at' => 'datetime',
            'last_login_at' => 'datetime',
            'password_changed_at' => 'datetime',
            'locked_until' => 'datetime',
            'deletion_requested_at' => 'datetime',
            'purge_after' => 'datetime',
            'deleted_at' => 'datetime',
            'password' => 'hashed',
            'is_protected' => 'boolean',
        ];
    }

    /**
     * Направление пользователя.
     *
     * @return BelongsTo<Direction, $this>
     */
    public function direction(): BelongsTo
    {
        return $this->belongsTo(Direction::class);
    }

    /**
     * Попытки пользователя.
     *
     * @return HasMany<AssessmentAttempt, $this>
     */
    public function assessmentAttempts(): HasMany
    {
        return $this->hasMany(AssessmentAttempt::class);
    }

    // Роль в терминах мобильного клиента: student, teacher или admin.
    public function mobileRole(): string
    {
        return match ($this->role) {
            self::ROLE_ADMIN => 'admin',
            self::ROLE_STAFF => 'teacher',
            default => 'student',
        };
    }

    // Обратное преобразование: роль клиента в роль на сервере.
    public static function roleFromMobile(string $role): string
    {
        return match ($role) {
            'admin' => self::ROLE_ADMIN,
            'teacher' => self::ROLE_STAFF,
            default => self::ROLE_USER,
        };
    }

    // Сотрудник или админ, то есть есть доступ к управлению.
    public function isManager(): bool
    {
        return in_array($this->role, [self::ROLE_ADMIN, self::ROLE_STAFF], true);
    }

    public function isAdmin(): bool
    {
        return $this->role === self::ROLE_ADMIN;
    }

    // Заблокирован вручную или удалён.
    public function isBlocked(): bool
    {
        return $this->status === self::STATUS_BLOCKED || $this->deleted_at !== null;
    }

    // Выдаёт external_id, если записи он ещё не достался.
    public function ensureExternalId(): string
    {
        if (empty($this->external_id)) {
            $this->forceFill(['external_id' => (string) Str::uuid()])->save();
        }

        return $this->external_id;
    }
}
