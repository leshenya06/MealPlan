using Microsoft.AspNetCore.Authentication.JwtBearer;
using Microsoft.IdentityModel.Tokens;
using System.Security.Cryptography;
#if WITH_POSTGRES
using System.IdentityModel.Tokens.Jwt;
using System.Security.Claims;
using Microsoft.EntityFrameworkCore;
#endif

namespace MealPlan;

internal enum AccountRole
{
    User = 1,
    Admin = 2
}

internal static class AccountRoles
{
    internal const string Admin = "admin";
    internal const string User = "user";

    internal static string ToCode(this AccountRole role) => role switch
    {
        AccountRole.User => User,
        AccountRole.Admin => Admin,
        _ => throw new ArgumentOutOfRangeException(nameof(role))
    };

    internal static AccountRole? FromCode(string? code) => code switch
    {
        User => AccountRole.User,
        Admin => AccountRole.Admin,
        _ => null
    };
}

internal sealed class AccountAuthentication
{
    private const string Issuer = "MealPlan";
    private const string Audience = "MealPlan.Api";
    private readonly SymmetricSecurityKey key;

    internal AccountAuthentication(string? configuredKey)
    {
        var bytes = string.IsNullOrWhiteSpace(configuredKey)
            ? RandomNumberGenerator.GetBytes(32) : Convert.FromHexString(configuredKey);
        if (bytes.Length < 32)
            throw new InvalidOperationException("Authentication__SigningKey должен содержать не менее 32 байт в шестнадцатеричном виде.");
        key = new SymmetricSecurityKey(bytes);
    }

    internal void Configure(JwtBearerOptions options)
    {
        options.MapInboundClaims = false;
        options.TokenValidationParameters = new TokenValidationParameters
        {
            IssuerSigningKey = key,
            ValidateIssuerSigningKey = true,
            ValidIssuer = Issuer,
            ValidateIssuer = true,
            ValidAudience = Audience,
            ValidateAudience = true,
            ValidateLifetime = true,
            RequireExpirationTime = true,
            ValidAlgorithms = [SecurityAlgorithms.HmacSha256],
            RoleClaimType = "role",
            ClockSkew = TimeSpan.FromSeconds(15)
        };
#if WITH_POSTGRES
        options.Events = new JwtBearerEvents
        {
            OnTokenValidated = async context =>
            {
                var database = context.HttpContext.RequestServices.GetService<AccountDatabase>();
                var principal = context.Principal;
                var role = AccountRoles.FromCode(principal?.FindFirstValue("role"));
                if (database is null ||
                    role is not { } accountRole ||
                    !Guid.TryParse(principal?.FindFirstValue("sid"), out var sessionId) ||
                    !Guid.TryParse(principal?.FindFirstValue("sub"), out var accountId) ||
                    !await database.Sessions.AnyAsync(session =>
                        session.Id == sessionId && session.AccountId == accountId &&
                        session.ExpiresAt > DateTimeOffset.UtcNow && session.Account.Role == accountRole,
                        context.HttpContext.RequestAborted))
                    context.Fail("Session expired or revoked.");
            }
        };
#endif
    }

#if WITH_POSTGRES
    internal string Issue(Account account, Guid sessionId)
    {
        var now = DateTime.UtcNow;
        return new JwtSecurityTokenHandler().WriteToken(new JwtSecurityToken(
            Issuer, Audience,
            [new Claim("sub", account.Id.ToString()), new Claim("sid", sessionId.ToString()), new Claim("role", account.Role.ToCode())],
            now, now.AddMinutes(15), new SigningCredentials(key, SecurityAlgorithms.HmacSha256)));
    }

    internal static string CreateRefreshToken() => Convert.ToHexString(RandomNumberGenerator.GetBytes(32));

    internal static string HashRefreshToken(string token) =>
        Convert.ToHexString(SHA256.HashData(System.Text.Encoding.UTF8.GetBytes(token)));
#endif
}
