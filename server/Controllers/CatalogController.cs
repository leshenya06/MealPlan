using Microsoft.AspNetCore.Authorization;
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

    [Authorize(Roles = AccountRoles.Admin)]
    [HttpPost("/api/products")]
    public async Task<ActionResult<Product>> Create(ProductInput input, CancellationToken cancellationToken)
    {
        if (Validate(input) is { } error) return Problem(title: error, statusCode: 400);
        var product = await store.CreateProductAsync(new Product(0, input.Name.Trim(), input.Unit), cancellationToken);
        return Created($"/api/products/{product.Id}", product);
    }

    [Authorize(Roles = AccountRoles.Admin)]
    [HttpPut("/api/products/{id:int}")]
    public async Task<ActionResult<Product>> Update(int id, ProductInput input, CancellationToken cancellationToken)
    {
        if (Validate(input) is { } error) return Problem(title: error, statusCode: 400);
        var product = new Product(id, input.Name.Trim(), input.Unit);
        return await store.UpdateProductAsync(product, cancellationToken) ? Ok(product)
            : Problem(title: "Ингредиент не найден.", statusCode: 404);
    }

    [Authorize(Roles = AccountRoles.Admin)]
    [HttpDelete("/api/products/{id:int}")]
    public async Task<IActionResult> Delete(int id, CancellationToken cancellationToken) =>
        await store.DeleteProductAsync(id, cancellationToken) ? NoContent()
            : Problem(title: "Ингредиент не найден.", statusCode: 404);

    private static string? Validate(ProductInput input)
    {
        if (string.IsNullOrWhiteSpace(input.Name) || input.Name.Trim().Length > 120)
            return "Введите название ингредиента длиной до 120 символов.";
        if (input.Unit is not ("г" or "мл" or "шт."))
            return "Выберите единицу измерения: г, мл или шт.";
        return null;
    }
}

public sealed record ProductInput(string Name, string Unit);
