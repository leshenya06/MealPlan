#if WITH_POSTGRES
using System.Security.Claims;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using Microsoft.EntityFrameworkCore;

namespace MealPlan;

[ApiController]
[Authorize(Roles = AccountRoles.User)]
[Route("api/meals")]
public sealed class MealHistoryController(IServiceProvider services) : ControllerBase
{
    private const string RecipeNotFoundType = "urn:mealplan:recipe-not-found";
    private AccountDatabase Database => services.GetRequiredService<AccountDatabase>();
    private Guid AccountId => Guid.Parse(User.FindFirstValue("sub")!);

    [HttpPost("cooked")]
    public async Task<IActionResult> Cooked(CookedInput input, CancellationToken cancellationToken)
    {
        if (input.EventId == Guid.Empty || input.RecipeId <= 0 ||
            input.CookedAtMillis <= 0 || input.CookedAtMillis > DateTimeOffset.UtcNow.AddMinutes(10).ToUnixTimeMilliseconds())
            return Problem(title: "Проверьте блюдо и дату приготовления.", statusCode: 400);

        var cookedAt = DateTimeOffset.FromUnixTimeMilliseconds(input.CookedAtMillis);
        var saved = await SaveForExistingRecipe(input.RecipeId, $$"""
            INSERT INTO "CookedMeals" ("AccountId", "EventId", "RecipeId", "CookedAt")
            VALUES ({{AccountId}}, {{input.EventId}}, {{input.RecipeId}}, {{cookedAt}})
            ON CONFLICT ("AccountId", "EventId") DO NOTHING
            """, cancellationToken);
        if (saved || await Database.CookedMeals.AnyAsync(item =>
                item.AccountId == AccountId && item.EventId == input.EventId && item.RecipeId == input.RecipeId,
                cancellationToken))
            return NoContent();
        return RecipeNotFound();
    }

    [HttpGet("favorites")]
    public Task<int[]> Favorites(CancellationToken cancellationToken) =>
        Database.Favorites.Where(item => item.AccountId == AccountId).Select(item => item.RecipeId)
            .ToArrayAsync(cancellationToken);

    [HttpPut("favorites/{recipeId:int}")]
    public async Task<IActionResult> SetFavorite(int recipeId, CancellationToken cancellationToken)
    {
        if (recipeId <= 0) return BadRequest();
        var saved = await SaveForExistingRecipe(recipeId, $$"""
            INSERT INTO "FavoriteMeals" ("AccountId", "RecipeId") VALUES ({{AccountId}}, {{recipeId}})
            ON CONFLICT ("AccountId", "RecipeId") DO NOTHING
            """, cancellationToken);
        return saved ? NoContent() : RecipeNotFound();
    }

    [HttpDelete("favorites/{recipeId:int}")]
    public async Task<IActionResult> RemoveFavorite(int recipeId, CancellationToken cancellationToken)
    {
        await Database.Favorites.Where(item => item.AccountId == AccountId && item.RecipeId == recipeId)
            .ExecuteDeleteAsync(cancellationToken);
        return NoContent();
    }

    private async Task<bool> SaveForExistingRecipe(int recipeId, FormattableString command, CancellationToken cancellationToken)
    {
        var database = Database.Database;
        await using var transaction = await database.BeginTransactionAsync(cancellationToken);
        // Keep the recipe from being deleted between validation and the insert.
        var exists = await database.SqlQuery<bool>($$"""
            SELECT EXISTS (
                SELECT 1 FROM "Recipes" WHERE "Id" = {{recipeId}} FOR KEY SHARE
            ) AS "Value"
            """).SingleAsync(cancellationToken);
        if (!exists) return false;

        await database.ExecuteSqlInterpolatedAsync(command, cancellationToken);
        await transaction.CommitAsync(cancellationToken);
        return true;
    }

    private ObjectResult RecipeNotFound() =>
        Problem(title: "Рецепт не найден в каталоге.", statusCode: 404, type: RecipeNotFoundType);

    public sealed record CookedInput(Guid EventId, int RecipeId, long CookedAtMillis);
}
#endif
