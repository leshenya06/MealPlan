using System.Security.Claims;
#if WITH_POSTGRES
using Microsoft.EntityFrameworkCore;
#endif
using Microsoft.AspNetCore.Mvc;

namespace MealPlan;

[ApiController]
[Route("api/plan")]
public sealed class PlansController(ICatalogStore store) : ControllerBase
{
    [HttpPost]
    public Task<ActionResult<Plan>> Generate(PlanRequest request, CancellationToken cancellationToken) =>
        RunAsync(planner => planner.Generate(request), cancellationToken);

    [HttpPost("replace")]
    public Task<ActionResult<Plan>> Replace(ReplaceRequest request, CancellationToken cancellationToken) =>
        RunAsync(planner => planner.Replace(request), cancellationToken);

    private async Task<ActionResult<Plan>> RunAsync(Func<Planner, Plan> action, CancellationToken cancellationToken)
    {
        if (Request.Headers.ContainsKey("Authorization") && User.Identity?.IsAuthenticated != true)
            return Problem(title: "Сеанс завершён. Войдите снова.", statusCode: 401);
        if (User.IsInRole(AccountRoles.Admin))
            return Forbid();
        var catalog = await store.LoadAsync(cancellationToken);
        try
        {
            var penalties = await LoadHistoryPenalties(cancellationToken);
            return Ok(action(new Planner(catalog, penalties)));
        }
        catch (PlanException exception)
        {
            return Problem(title: exception.Message, statusCode: exception.StatusCode);
        }
    }

    private async Task<IReadOnlyDictionary<int, long>> LoadHistoryPenalties(CancellationToken cancellationToken)
    {
#if WITH_POSTGRES
        var accounts = HttpContext.RequestServices.GetService<AccountDatabase>();
        if (accounts is not null && Guid.TryParse(User.FindFirstValue("sub"), out var accountId))
        {
            var now = DateTimeOffset.UtcNow;
            var favorites = (await accounts.Favorites.Where(item => item.AccountId == accountId)
                .Select(item => item.RecipeId).ToArrayAsync(cancellationToken)).ToHashSet();
            var history = await accounts.CookedMeals
                .Where(item => item.AccountId == accountId && item.CookedAt > now.AddDays(-14))
                .GroupBy(item => item.RecipeId)
                .Select(group => new { RecipeId = group.Key, LastCookedAt = group.Max(item => item.CookedAt) })
                .ToArrayAsync(cancellationToken);
            return history.ToDictionary(item => item.RecipeId, item =>
            {
                var days = favorites.Contains(item.RecipeId) ? 7 : 14;
                return Math.Max(0, (item.LastCookedAt - now.AddDays(-days)).Ticks);
            });
        }
#endif
        return new Dictionary<int, long>();
    }
}
