#if WITH_POSTGRES
using Microsoft.AspNetCore.Identity;
using Microsoft.EntityFrameworkCore;

namespace MealPlan;

internal sealed class AccountDatabase(DbContextOptions<AccountDatabase> options) : DbContext(options)
{
    internal DbSet<Account> Accounts => Set<Account>();
    internal DbSet<AccountSession> Sessions => Set<AccountSession>();

    internal DbSet<CookedMeal> CookedMeals => Set<CookedMeal>();
    internal DbSet<FavoriteMeal> Favorites => Set<FavoriteMeal>();

    protected override void OnModelCreating(ModelBuilder builder)
    {
        var roles = builder.Entity<RoleEntry>();
        roles.ToTable("Roles").HasKey(role => role.Id);
        roles.Property(role => role.Id).ValueGeneratedNever();
        roles.HasIndex(role => role.Name).IsUnique();

        builder.Entity<CookedMeal>().ToTable("CookedMeals").HasKey(item => new { item.AccountId, item.EventId });
        builder.Entity<FavoriteMeal>().ToTable("FavoriteMeals").HasKey(item => new { item.AccountId, item.RecipeId });
        builder.Entity<Account>().ToTable("Accounts");
        builder.Entity<Account>().Property(account => account.Role).HasColumnName("RoleId");
        builder.Entity<Account>().HasOne<RoleEntry>().WithMany().HasForeignKey(account => account.Role)
            .HasConstraintName("FK_Accounts_Roles_RoleId").OnDelete(DeleteBehavior.NoAction);
        builder.Entity<Account>().HasIndex(account => account.NormalizedLogin).IsUnique();
        builder.Entity<AccountSession>().ToTable("AccountSessions");
        builder.Entity<AccountSession>().HasIndex(session => session.RefreshHash).IsUnique();
        builder.Entity<AccountSession>().HasOne(session => session.Account).WithMany()
            .HasForeignKey(session => session.AccountId).OnDelete(DeleteBehavior.Cascade);
    }

    internal async Task InitializeAsync()
    {
        await using var transaction = await Database.BeginTransactionAsync();
        await Database.ExecuteSqlRawAsync("SELECT pg_advisory_xact_lock(48701931)");
        await InitializeRolesAsync();
        var exists = await Database.SqlQueryRaw<bool>(
            """SELECT to_regclass('"Accounts"') IS NOT NULL AS "Value" """).SingleAsync();
        if (!exists)
        {
            await Database.ExecuteSqlRawAsync("""
                CREATE TABLE "Accounts" (
                    "Id" uuid PRIMARY KEY,
                    "Login" text NOT NULL,
                    "NormalizedLogin" text NOT NULL UNIQUE,
                    "DisplayName" text NOT NULL,
                    "PasswordHash" text NOT NULL,
                    "RoleId" integer NOT NULL
                        CONSTRAINT "FK_Accounts_Roles_RoleId" REFERENCES "Roles" ("Id")
                );
                CREATE TABLE "AccountSessions" (
                    "Id" uuid PRIMARY KEY,
                    "AccountId" uuid NOT NULL REFERENCES "Accounts" ("Id") ON DELETE CASCADE,
                    "RefreshHash" text NOT NULL UNIQUE,
                    "ExpiresAt" timestamptz NOT NULL
                );
                CREATE INDEX "IX_AccountSessions_AccountId" ON "AccountSessions" ("AccountId");
                """);
            var admin = new Account { Login = "admin", NormalizedLogin = "ADMIN", DisplayName = "Администратор", Role = AccountRole.Admin };
            admin.PasswordHash = new PasswordHasher<Account>().HashPassword(admin, "admin");
            Accounts.Add(admin);
            await SaveChangesAsync();
        }
        await Database.ExecuteSqlRawAsync("""
            CREATE TABLE IF NOT EXISTS "CookedMeals" (
                "AccountId" uuid NOT NULL REFERENCES "Accounts" ("Id") ON DELETE CASCADE,
                "EventId" uuid NOT NULL,
                "RecipeId" integer NOT NULL,
                "CookedAt" timestamptz NOT NULL,
                PRIMARY KEY ("AccountId", "EventId")
            );
            CREATE INDEX IF NOT EXISTS "IX_CookedMeals_AccountId_CookedAt" ON "CookedMeals" ("AccountId", "CookedAt");
            CREATE TABLE IF NOT EXISTS "FavoriteMeals" (
                "AccountId" uuid NOT NULL REFERENCES "Accounts" ("Id") ON DELETE CASCADE,
                "RecipeId" integer NOT NULL,
                PRIMARY KEY ("AccountId", "RecipeId")
            );
            """);
        await transaction.CommitAsync();
    }

    private async Task InitializeRolesAsync()
    {
        var oldCatalog = await HasColumnAsync("\"Roles\"", "Code");
        if (oldCatalog)
        {
            await Database.ExecuteSqlRawAsync("""
                ALTER TABLE "Roles" RENAME COLUMN "Code" TO "Name";
                ALTER TABLE "Roles" ADD COLUMN "Id" integer;
                """);
            await Database.ExecuteSqlInterpolatedAsync($$"""
                UPDATE "Roles" SET "Id" = CASE "Name"
                    WHEN {{AccountRoles.User}} THEN {{(int)AccountRole.User}}
                    WHEN {{AccountRoles.Admin}} THEN {{(int)AccountRole.Admin}}
                END;
                """);
        }
        else
        {
            await Database.ExecuteSqlRawAsync("""
                CREATE TABLE IF NOT EXISTS "Roles" (
                    "Id" integer PRIMARY KEY,
                    "Name" text NOT NULL UNIQUE
                );
                """);
        }

        await Database.ExecuteSqlInterpolatedAsync($$"""
            INSERT INTO "Roles" ("Id", "Name")
            VALUES ({{(int)AccountRole.User}}, {{AccountRoles.User}}),
                   ({{(int)AccountRole.Admin}}, {{AccountRoles.Admin}})
            ON CONFLICT ("Name") DO NOTHING;
            """);

        var oldAccounts = await HasColumnAsync("\"Accounts\"", "Role");
        if (oldAccounts)
        {
            await Database.ExecuteSqlRawAsync("""
                ALTER TABLE "Accounts" ADD COLUMN "RoleId" integer;
                UPDATE "Accounts" AS account SET "RoleId" = role."Id"
                    FROM "Roles" AS role WHERE account."Role" = role."Name";
                ALTER TABLE "Accounts" ALTER COLUMN "RoleId" SET NOT NULL;
                ALTER TABLE "Accounts" DROP COLUMN "Role";
                """);
        }
        if (oldCatalog)
        {
            await Database.ExecuteSqlRawAsync("""
                ALTER TABLE "Roles" DROP CONSTRAINT "Roles_pkey",
                    ADD PRIMARY KEY ("Id"), ADD UNIQUE ("Name");
                """);
        }
        if (oldAccounts)
        {
            await Database.ExecuteSqlRawAsync("""
                ALTER TABLE "Accounts" ADD CONSTRAINT "FK_Accounts_Roles_RoleId"
                    FOREIGN KEY ("RoleId") REFERENCES "Roles" ("Id");
                """);
        }
    }

    private Task<bool> HasColumnAsync(string table, string column) => Database.SqlQuery<bool>($$"""
        SELECT EXISTS (
            SELECT 1 FROM pg_attribute
            WHERE attrelid = to_regclass({{table}}) AND attname = {{column}}
                AND attnum > 0 AND NOT attisdropped
        ) AS "Value"
        """).SingleAsync();
}

internal sealed class Account
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public string Login { get; set; } = "";
    public string NormalizedLogin { get; set; } = "";
    public string DisplayName { get; set; } = "";
    public string PasswordHash { get; set; } = "";
    public AccountRole Role { get; set; } = AccountRole.User;
}

internal sealed record RoleEntry(AccountRole Id, string Name);

internal sealed class AccountSession
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public Guid AccountId { get; set; }
    public Account Account { get; set; } = null!;
    public string RefreshHash { get; set; } = "";
    public DateTimeOffset ExpiresAt { get; set; }
}
internal sealed record CookedMeal(Guid AccountId, Guid EventId, int RecipeId, DateTimeOffset CookedAt);
internal sealed record FavoriteMeal(Guid AccountId, int RecipeId);
#endif
