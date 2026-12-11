using Microsoft.AspNetCore.Mvc;

namespace MealPlan;

[ApiController]
public sealed class CatalogController(ICatalogStore store) : ControllerBase
{
    [HttpGet("/health")]
    public IActionResult Health() => Ok(new { status = "ok" });

    [HttpGet("/api/products")]
    public async Task<ActionResult<Product[]>> Products(CancellationToken cancellationToken)
    {
        var catalog = await store.LoadAsync(cancellationToken);
        return Ok(catalog.Products);
    }
}
