using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;

namespace MealPlan;

public sealed record RecipeInput(string Name, string[] Meals, string Instructions, Ingredient[] Ingredients);

[ApiController]
[Route("api/recipes")]
public sealed class RecipesController(ICatalogStore store) : ControllerBase
{
    [HttpGet]
    public async Task<ActionResult<Recipe[]>> List(string? meal, string? q, string? ingredient,
        CancellationToken cancellationToken)
    {
        var catalog = await store.LoadAsync(cancellationToken);
        if (!string.IsNullOrWhiteSpace(meal) && !MealTypes.All.Contains(meal))
            return Problem(title: "Неизвестный приём пищи.", statusCode: 400);

        var names = catalog.Products.ToDictionary(product => product.Id, product => product.Name);
        var recipes = catalog.Recipes
            .Where(recipe => string.IsNullOrWhiteSpace(meal) || recipe.Meals.Contains(meal))
            .Where(recipe => Matches(recipe.Name, q))
            .Where(recipe => string.IsNullOrWhiteSpace(ingredient) ||
                recipe.Ingredients.Any(item => Matches(names[item.ProductId], ingredient)))
            .OrderBy(recipe => recipe.Name, StringComparer.Create(new System.Globalization.CultureInfo("ru-RU"), true))
            .ThenBy(recipe => recipe.Id)
            .ToArray();
        return Ok(recipes);
    }

    [HttpGet("{id:int}")]
    public async Task<ActionResult<Recipe>> Get(int id, CancellationToken cancellationToken)
    {
        var catalog = await store.LoadAsync(cancellationToken);
        var recipe = catalog.Recipes.FirstOrDefault(recipe => recipe.Id == id);
        return recipe is null ? Missing() : Ok(recipe);
    }

    [Authorize(Roles = AccountRoles.Admin)]
    [HttpPost]
    public async Task<ActionResult<Recipe>> Create(RecipeInput input, CancellationToken cancellationToken)
    {
        var catalog = await store.LoadAsync(cancellationToken);
        if (Validate(input, catalog) is { } error)
            return Problem(title: error, statusCode: 400);

        var recipe = await store.CreateAsync(ToRecipe(0, input), cancellationToken);
        return CreatedAtAction(nameof(Get), new { id = recipe.Id }, recipe);
    }

    [Authorize(Roles = AccountRoles.Admin)]
    [HttpPut("{id:int}")]
    public async Task<ActionResult<Recipe>> Update(int id, RecipeInput input, CancellationToken cancellationToken)
    {
        var catalog = await store.LoadAsync(cancellationToken);
        if (!catalog.Recipes.Any(recipe => recipe.Id == id))
            return Missing();
        if (Validate(input, catalog) is { } error)
            return Problem(title: error, statusCode: 400);

        var recipe = ToRecipe(id, input);
        return await store.UpdateAsync(recipe, cancellationToken) ? Ok(recipe) : Missing();
    }

    [Authorize(Roles = AccountRoles.Admin)]
    [HttpDelete("{id:int}")]
    public async Task<IActionResult> Delete(int id, CancellationToken cancellationToken) =>
        await store.DeleteAsync(id, cancellationToken) ? NoContent() : Missing();

    private ObjectResult Missing() => Problem(title: "Рецепт не найден.", statusCode: 404);

    private static bool Matches(string text, string? query) =>
        string.IsNullOrWhiteSpace(query) || text.Contains(query.Trim(), StringComparison.OrdinalIgnoreCase);

    private static string? Validate(RecipeInput input, Catalog catalog)
    {
        if (string.IsNullOrWhiteSpace(input.Name) || input.Name.Trim().Length > 120)
            return "Введите название рецепта длиной до 120 символов.";
        if (string.IsNullOrWhiteSpace(input.Instructions) || input.Instructions.Trim().Length > 5000)
            return "Введите способ приготовления длиной до 5000 символов.";
        if (input.Meals is not { Length: > 0 } || input.Meals.Except(MealTypes.All).Any() ||
            input.Meals.Distinct().Count() != input.Meals.Length)
            return "Выберите один или несколько разных приёмов пищи.";
        if (input.Ingredients is not { Length: > 0 })
            return "Добавьте хотя бы один ингредиент.";

        var productIds = catalog.Products.Select(product => product.Id).ToHashSet();
        if (input.Ingredients.Any(item => item is null || !productIds.Contains(item.ProductId) ||
            item.Amount is <= 0 or > 100000 || decimal.Round(item.Amount, 3) != item.Amount))
            return "Укажите продукты из каталога и положительные количества с точностью до трёх знаков.";
        if (input.Ingredients.Select(item => item.ProductId).Distinct().Count() != input.Ingredients.Length)
            return "Каждый ингредиент можно добавить только один раз.";

        return null;
    }

    private static Recipe ToRecipe(int id, RecipeInput input) => new(id, input.Name.Trim(),
        MealTypes.All.Intersect(input.Meals).ToArray(), input.Instructions.Trim(), input.Ingredients);
}
