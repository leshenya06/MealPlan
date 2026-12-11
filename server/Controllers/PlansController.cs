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
        var catalog = await store.LoadAsync(cancellationToken);
        try
        {
            return Ok(action(new Planner(catalog)));
        }
        catch (PlanException exception)
        {
            return Problem(title: exception.Message, statusCode: exception.StatusCode);
        }
    }
}
