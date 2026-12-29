<?php

namespace Tests\Feature;

use App\Models\User;
use Database\Seeders\DatabaseSeeder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\Hash;
use Tests\TestCase;

// При первом запуске создаются два администратора, РИТГ и ВТ, с паролем
// Admin12345. Сид идемпотентен: существующий пароль не перезаписывается.
class AdminSeederTest extends TestCase
{
    use RefreshDatabase;

    // Сид создаёт обоих админов с паролем по умолчанию
    public function test_seeder_creates_both_brand_admins_with_default_password(): void
    {
        $this->seed(DatabaseSeeder::class);

        $ritg = User::where('email', 'admin@ritg.ru')->first();
        $vt = User::where('email', 'admin@ulstu.ru')->first();

        $this->assertNotNull($ritg);
        $this->assertNotNull($vt);

        foreach ([$ritg, $vt] as $admin) {
            $this->assertSame(User::ROLE_ADMIN, $admin->role);
            $this->assertSame(User::STATUS_ACTIVE, $admin->status);
            $this->assertNotNull($admin->email_verified_at);
            $this->assertTrue(Hash::check('Admin12345', $admin->password));
        }

        $this->assertSame('Администратор РИТГ', $ritg->name);
        $this->assertSame('Администратор кафедры ВТ', $vt->name);
    }

    // Пароль уже созданного админа остаётся прежним
    public function test_seeder_does_not_overwrite_existing_password(): void
    {
        $existing = User::factory()->create([
            'email' => 'admin@ritg.ru',
            'password' => Hash::make('my-own-password'),
        ]);

        $this->seed(DatabaseSeeder::class);

        $existing->refresh();

        $this->assertSame(User::ROLE_ADMIN, $existing->role);
        $this->assertTrue(Hash::check('my-own-password', $existing->password));
        $this->assertFalse(Hash::check('Admin12345', $existing->password));
        $this->assertNotNull($existing->email_verified_at);
    }
}
