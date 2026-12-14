#if WITH_POSTGRES
using System.Security.Claims;
using System.Text.RegularExpressions;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Identity;
using Microsoft.AspNetCore.Mvc;
using Microsoft.AspNetCore.RateLimiting;
using Microsoft.EntityFrameworkCore;
using Npgsql;

namespace MealPlan;

[ApiController]
[Route("api/accounts")]
public sealed partial class AccountsController : ControllerBase
{
    private const string RefreshCookie = "mealplan_refresh";
    private const string CookiePath = "/api/accounts";
    private static readonly PasswordHasher<Account> Hasher = new();
    private static readonly Account DummyAccount = new();
    private static readonly string DummyHash = Hasher.HashPassword(DummyAccount, "unavailable-account");
    private readonly AccountDatabase? database;
    private readonly AccountAuthentication tokens;

    public AccountsController(IServiceProvider services)
    {
        database = services.GetService<AccountDatabase>();
        tokens = services.GetRequiredService<AccountAuthentication>();
    }

    [HttpPost("register")]
    [EnableRateLimiting("account-entry")]
    public Task<IActionResult> Register(NewAccount input, CancellationToken cancellationToken) =>
        Create(input, AccountRole.User, cancellationToken);

    [HttpPost("administrators")]
    [Authorize(Roles = AccountRoles.Admin)]
    public Task<IActionResult> CreateAdministrator(NewAccount input, CancellationToken cancellationToken) =>
        Create(input, AccountRole.Admin, cancellationToken);

    [HttpPost("login")]
    [EnableRateLimiting("account-entry")]
    public async Task<IActionResult> Login(LoginInput input, CancellationToken cancellationToken)
    {
        if (database is null) return DatabaseUnavailable();
        if (input.Login.Length > 40 || input.Password.Length > 128) return BadCredentials();

        await using var transaction = await database.Database.BeginTransactionAsync(cancellationToken);
        var normalized = Normalize(input.Login);
        var account = await database.Accounts
            .FromSqlInterpolated($$"""SELECT * FROM "Accounts" WHERE "NormalizedLogin" = {{normalized}} FOR UPDATE""")
            .SingleOrDefaultAsync(cancellationToken);
        var result = Hasher.VerifyHashedPassword(account ?? DummyAccount, account?.PasswordHash ?? DummyHash, input.Password);
        if (account is null || result == PasswordVerificationResult.Failed) return BadCredentials();
        if (account.Role != (input.Browser ? AccountRole.Admin : AccountRole.User))
            return Problem(title: input.Browser ? "Вход доступен только администраторам." :
                "В мобильное приложение могут войти только пользователи.", statusCode: 403);
        if (result == PasswordVerificationResult.SuccessRehashNeeded)
            account.PasswordHash = Hasher.HashPassword(account, input.Password);

        await database.Sessions.Where(session => session.AccountId == account.Id && session.ExpiresAt <= DateTimeOffset.UtcNow)
            .ExecuteDeleteAsync(cancellationToken);
        var refresh = AccountAuthentication.CreateRefreshToken();
        var session = new AccountSession
        {
            AccountId = account.Id,
            RefreshHash = AccountAuthentication.HashRefreshToken(refresh),
            ExpiresAt = DateTimeOffset.UtcNow.AddDays(30)
        };
        database.Sessions.Add(session);
        await database.SaveChangesAsync(cancellationToken);
        await transaction.CommitAsync(cancellationToken);
        return SessionResult(account, session, refresh, input.Browser);
    }

    [HttpPost("refresh")]
    public async Task<IActionResult> Refresh(RefreshInput input, CancellationToken cancellationToken)
    {
        if (database is null) return DatabaseUnavailable();
        var browser = input.RefreshToken is null;
        var previous = input.RefreshToken ?? Request.Cookies[RefreshCookie];
        if (previous is null || previous.Length != 64) return SessionExpired();

        var previousHash = AccountAuthentication.HashRefreshToken(previous);
        var session = await database.Sessions.AsNoTracking().Include(session => session.Account)
            .SingleOrDefaultAsync(session => session.RefreshHash == previousHash && session.ExpiresAt > DateTimeOffset.UtcNow,
                cancellationToken);
        if (session is null || session.Account.Role != (browser ? AccountRole.Admin : AccountRole.User))
            return SessionExpired();

        var refresh = AccountAuthentication.CreateRefreshToken();
        var refreshHash = AccountAuthentication.HashRefreshToken(refresh);
        var affected = await database.Sessions
            .Where(item => item.Id == session.Id && item.RefreshHash == previousHash && item.ExpiresAt > DateTimeOffset.UtcNow)
            .ExecuteUpdateAsync(setters => setters.SetProperty(item => item.RefreshHash, refreshHash), cancellationToken);
        return affected == 1 ? SessionResult(session.Account, session, refresh, browser) : SessionExpired();
    }

    [HttpGet("me")]
    [Authorize]
    public async Task<IActionResult> Me(CancellationToken cancellationToken)
    {
        if (database is null) return DatabaseUnavailable();
        var account = await database.Accounts.AsNoTracking().SingleOrDefaultAsync(item => item.Id == AccountId, cancellationToken);
        return account is null ? SessionExpired() : Ok(Profile(account));
    }

    [HttpPut("me")]
    [Authorize]
    public async Task<IActionResult> Update(UpdateAccount input, CancellationToken cancellationToken)
    {
        if (database is null) return DatabaseUnavailable();
        if (ValidateProfile(input.Login, input.DisplayName, input.NewPassword) is { } validation) return validation;

        await using var transaction = await database.Database.BeginTransactionAsync(cancellationToken);
        var account = await LockAccount(cancellationToken);
        if (account is null) return SessionExpired();
        if (!PasswordMatches(account, input.CurrentPassword)) return BadCredentials();

        account.Login = input.Login.Trim();
        account.NormalizedLogin = Normalize(input.Login);
        account.DisplayName = input.DisplayName.Trim();
        if (input.NewPassword is not null)
        {
            account.PasswordHash = Hasher.HashPassword(account, input.NewPassword);
            await database.Sessions.Where(session => session.AccountId == account.Id && session.Id != SessionId)
                .ExecuteDeleteAsync(cancellationToken);
        }
        try
        {
            await database.SaveChangesAsync(cancellationToken);
            await transaction.CommitAsync(cancellationToken);
        }
        catch (DbUpdateException error) when (IsDuplicate(error))
        {
            return LoginConflict();
        }
        return Ok(Profile(account));
    }

    [HttpPost("logout")]
    [Authorize]
    public async Task<IActionResult> Logout(CancellationToken cancellationToken)
    {
        if (database is null) return DatabaseUnavailable();
        await database.Sessions.Where(session => session.Id == SessionId && session.AccountId == AccountId)
            .ExecuteDeleteAsync(cancellationToken);
        ClearCookie();
        return NoContent();
    }

    [HttpDelete("me")]
    [Authorize]
    public async Task<IActionResult> Delete(PasswordInput input, CancellationToken cancellationToken)
    {
        if (database is null) return DatabaseUnavailable();
        await using var transaction = await database.Database.BeginTransactionAsync(cancellationToken);
        var account = await LockAccount(cancellationToken);
        if (account is null) return SessionExpired();
        if (!PasswordMatches(account, input.Password)) return BadCredentials();
        database.Accounts.Remove(account);
        await database.SaveChangesAsync(cancellationToken);
        await transaction.CommitAsync(cancellationToken);
        ClearCookie();
        return NoContent();
    }

    private Guid AccountId => Guid.Parse(User.FindFirstValue("sub")!);
    private Guid SessionId => Guid.Parse(User.FindFirstValue("sid")!);

    private Task<Account?> LockAccount(CancellationToken cancellationToken) => database!.Accounts
        .FromSqlInterpolated($$"""SELECT * FROM "Accounts" WHERE "Id" = {{AccountId}} FOR UPDATE""")
        .SingleOrDefaultAsync(cancellationToken);

    private async Task<IActionResult> Create(NewAccount input, AccountRole role, CancellationToken cancellationToken)
    {
        if (database is null) return DatabaseUnavailable();
        if (ValidateProfile(input.Login, input.DisplayName, input.Password) is { } validation) return validation;
        var account = new Account
        {
            Login = input.Login.Trim(), NormalizedLogin = Normalize(input.Login),
            DisplayName = input.DisplayName.Trim(), Role = role
        };
        account.PasswordHash = Hasher.HashPassword(account, input.Password);
        database.Accounts.Add(account);
        try { await database.SaveChangesAsync(cancellationToken); }
        catch (DbUpdateException error) when (IsDuplicate(error)) { return LoginConflict(); }
        return StatusCode(201, Profile(account));
    }

    private IActionResult SessionResult(Account account, AccountSession session, string refresh, bool browser)
    {
        Response.Headers.CacheControl = "no-store";
        if (browser)
            Response.Cookies.Append(RefreshCookie, refresh, new CookieOptions
            {
                HttpOnly = true, Secure = Request.IsHttps, SameSite = SameSiteMode.Strict,
                Path = CookiePath, Expires = session.ExpiresAt
            });
        return Ok(new { profile = Profile(account), accessToken = tokens.Issue(account, session.Id),
            refreshToken = browser ? null : refresh });
    }

    private void ClearCookie() => Response.Cookies.Delete(RefreshCookie, new CookieOptions
    {
        HttpOnly = true, Secure = Request.IsHttps, SameSite = SameSiteMode.Strict, Path = CookiePath
    });

    private IActionResult? ValidateProfile(string login, string displayName, string? password)
    {
        if (!LoginPattern().IsMatch(login.Trim()))
            return Problem(title: "Логин должен содержать от 3 до 40 латинских букв, цифр, точек, дефисов или подчёркиваний.", statusCode: 400);
        if (displayName.Trim().Length is < 1 or > 80)
            return Problem(title: "Введите имя длиной от 1 до 80 символов.", statusCode: 400);
        if (password is not null && (password.Length is < 8 or > 128 || string.IsNullOrWhiteSpace(password)))
            return Problem(title: "Новый пароль должен содержать от 8 до 128 символов.", statusCode: 400);
        return null;
    }

    private static bool IsDuplicate(DbUpdateException error) =>
        error.InnerException is PostgresException { SqlState: PostgresErrorCodes.UniqueViolation };

    private static string Normalize(string login) => login.Trim().ToUpperInvariant();
    private static object Profile(Account account) =>
        new { account.Id, account.Login, account.DisplayName, Role = account.Role.ToCode() };
    private static bool PasswordMatches(Account account, string password) => password.Length <= 128 &&
        Hasher.VerifyHashedPassword(account, account.PasswordHash, password) != PasswordVerificationResult.Failed;
    private IActionResult BadCredentials() => Problem(title: "Неверный логин или пароль.", statusCode: 401);
    private IActionResult SessionExpired() => Problem(title: "Сеанс завершён. Войдите снова.", statusCode: 401);
    private IActionResult LoginConflict() => Problem(title: "Этот логин уже занят.", statusCode: 409);
    private IActionResult DatabaseUnavailable() => Problem(title: "Для учётных записей требуется PostgreSQL.", statusCode: 503);

    [GeneratedRegex(@"\A[A-Za-z0-9._-]{3,40}\z")]
    private static partial Regex LoginPattern();

    public sealed record NewAccount(string Login, string DisplayName, string Password);
    public sealed record LoginInput(string Login, string Password, bool Browser = false);
    public sealed record RefreshInput(string? RefreshToken);
    public sealed record UpdateAccount(string Login, string DisplayName, string CurrentPassword, string? NewPassword);
    public sealed record PasswordInput(string Password);
}
#endif
