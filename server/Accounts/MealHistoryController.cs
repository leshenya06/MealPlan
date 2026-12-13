#if WITH_POSTGRES
using System.Security.Claims;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using Microsoft.EntityFrameworkCore;

namespace MealPlan;

[ApiController]
[Authorize]
[Route("api/meals")]
public sealed class MealHistoryController(IServiceProvider services) : ControllerBase
{
    private AccountDatabase Database => services.GetRequiredService<AccountDatabase>();
    private Guid AccountId => Guid.Parse(User.FindFirstValue("sub")!);

    [HttpPost("cooked")]
    public async Task<IActionResult> Cooked(CookedInput input, CancellationToken cancellationToken)
    {
        if (input.EventId == Guid.Empty || input.RecipeId <= 0 ||
            input.CookedAtMillis <= 0 || input.CookedAtMillis > DateTimeOffset.UtcNow.AddMinutes(10).ToUnixTimeMilliseconds())
            return Problem(title: "Проверьте блюдо и дату приготовления.", statusCode: 400);

        var cookedAt = DateTimeOffset.FromUnixTimeMilliseconds(input.CookedAtMillis);
        await Database.Database.ExecuteSqlInterpolatedAsync($$"""
            INSERT INTO "CookedMeals" ("AccountId", "EventId", "RecipeId", "CookedAt")
            VALUES ({{AccountId}}, {{input.EventId}}, {{input.RecipeId}}, {{cookedAt}})
            ON CONFLICT ("AccountId", "EventId") DO NOTHING
            """, cancellationToken);
        return NoContent();
    }

    [HttpGet("favorites")]
    public Task<int[]> Favorites(CancellationToken cancellationToken) =>
        Database.Favorites.Where(item => item.AccountId == AccountId).Select(item => item.RecipeId)
            .ToArrayAsync(cancellationToken);

    [HttpPut("favorites/{recipeId:int}")]
    public async Task<IActionResult> SetFavorite(int recipeId, CancellationToken cancellationToken)
    {
        if (recipeId <= 0) return BadRequest();
        await Database.Database.ExecuteSqlInterpolatedAsync($$"""
            INSERT INTO "FavoriteMeals" ("AccountId", "RecipeId") VALUES ({{AccountId}}, {{recipeId}})
            ON CONFLICT ("AccountId", "RecipeId") DO NOTHING
            """, cancellationToken);
        return NoContent();
    }

    [HttpDelete("favorites/{recipeId:int}")]
    public async Task<IActionResult> RemoveFavorite(int recipeId, CancellationToken cancellationToken)
    {
        await Database.Favorites.Where(item => item.AccountId == AccountId && item.RecipeId == recipeId)
            .ExecuteDeleteAsync(cancellationToken);
        return NoContent();
    }

    public sealed record CookedInput(Guid EventId, int RecipeId, long CookedAtMillis);
}
#endif
