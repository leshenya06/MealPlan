namespace MealPlan;

public sealed record PlanRequest(string[] Meals, int Portions, Ingredient[]? Stock = null,
    int[]? ExcludedProductIds = null, int[]? PreferredProductIds = null);
public sealed record Selection(string Meal, int RecipeId);
public sealed record ReplaceRequest(PlanRequest Options, Selection[] Selections, string Meal, int RecipeId);
public sealed record MealPlanItem(string Meal, Recipe Recipe, Recipe[] Alternatives);
public sealed record Purchase(Product Product, decimal Required, decimal InStock, decimal ToBuy);
public sealed record Plan(int Portions, MealPlanItem[] Meals, Purchase[] Shopping);
public sealed class PlanException(string message, int statusCode = 400) : Exception(message)
{
    public int StatusCode { get; } = statusCode;
}

public sealed class Planner(Catalog catalog, IReadOnlyDictionary<int, long>? historyPenalties = null)
{
    public Plan Generate(PlanRequest request)
    {
        var input = Validate(request);
        var selected = new Recipe[input.Meals.Length];
        Recipe[]? best = null;
        (int Repeats, long History, decimal StockCoverage, int Purchases, int Preferences) bestScore = default;

        FindBest(0);
        return Render(input, best!);

        void FindBest(int mealIndex)
        {
            if (mealIndex == selected.Length)
            {
                var score = Score(input, selected);
                if (best is null || score.CompareTo(bestScore) < 0)
                {
                    best = (Recipe[])selected.Clone();
                    bestScore = score;
                }
                return;
            }

            foreach (var recipe in input.Candidates[mealIndex])
            {
                selected[mealIndex] = recipe;
                FindBest(mealIndex + 1);
            }
        }
    }

    public Plan Replace(ReplaceRequest request)
    {
        if (request.Options is null || request.Selections is null)
            throw new PlanException("Нужны настройки и текущие блюда.");

        var input = Validate(request.Options);
        var mealIndex = Array.IndexOf(input.Meals, request.Meal);
        if (mealIndex < 0 || request.Selections.Length != input.Meals.Length ||
            request.Selections.Any(item => item is null || !input.Meals.Contains(item.Meal)) ||
            request.Selections.Select(item => item.Meal).Distinct().Count() != input.Meals.Length)
            throw new PlanException("Неверный состав текущего меню.");

        var selection = request.Selections.ToDictionary(item => item.Meal, item => item.RecipeId);
        var recipes = input.Meals.Select((meal, index) =>
        {
            if (!selection.TryGetValue(meal, out var currentId))
                throw new PlanException("В текущем меню отсутствует выбранный приём пищи.");

            var recipeId = index == mealIndex ? request.RecipeId : currentId;
            return input.Candidates[index].FirstOrDefault(recipe => recipe.Id == recipeId)
                ?? throw new PlanException("Рецепт недоступен для этого приёма пищи.", 422);
        }).ToArray();

        return Render(input, recipes);
    }

    private Input Validate(PlanRequest request)
    {
        if (request.Portions is < 1 or > 20)
            throw new PlanException("Число порций должно быть от 1 до 20.");
        if (request.Meals is not { Length: > 0 } ||
            request.Meals.Distinct().Count() != request.Meals.Length ||
            request.Meals.Except(MealTypes.All).Any())
            throw new PlanException("Выберите от одного до четырёх разных приёмов пищи.");

        var productIds = catalog.Products.Select(product => product.Id).ToHashSet();
        var excluded = (request.ExcludedProductIds ?? []).ToHashSet();
        var preferred = (request.PreferredProductIds ?? []).ToHashSet();
        var stock = request.Stock ?? [];
        if (!excluded.IsSubsetOf(productIds) || !preferred.IsSubsetOf(productIds) ||
            stock.Any(item => item is null || !productIds.Contains(item.ProductId) || item.Amount < 0) ||
            stock.Select(item => item.ProductId).Distinct().Count() != stock.Length)
            throw new PlanException("Проверьте продукты и количество запасов.");

        var meals = MealTypes.All.Intersect(request.Meals).ToArray();
        var candidates = meals.Select(meal => catalog.Recipes
            .Where(recipe => recipe.Meals.Contains(meal) &&
                recipe.Ingredients.All(ingredient => !excluded.Contains(ingredient.ProductId)))
            .OrderBy(recipe => recipe.Id)
            .ToArray()).ToArray();
        if (candidates.Any(options => options.Length == 0))
            throw new PlanException("Для одного из приёмов пищи нет рецептов с учётом исключений.", 422);

        return new Input(meals, request.Portions, stock.ToDictionary(item => item.ProductId, item => item.Amount),
            preferred, candidates);
    }

    private (int, long, decimal, int, int) Score(Input input, Recipe[] recipes)
    {
        var amounts = Required(input, recipes);
        var coverage = amounts.Average(item => Math.Min(item.Value, input.Stock.GetValueOrDefault(item.Key)) / item.Value);
        var history = historyPenalties is null ? 0 : recipes.Sum(recipe => historyPenalties.GetValueOrDefault(recipe.Id));
        return (recipes.Length - recipes.Select(recipe => recipe.Id).Distinct().Count(),
            history, -coverage,
            amounts.Count(item => item.Value > input.Stock.GetValueOrDefault(item.Key)),
            -amounts.Count(item => input.Preferred.Contains(item.Key)));
    }

    private Plan Render(Input input, Recipe[] recipes)
    {
        var meals = input.Meals.Select((meal, index) =>
        {
            var alternatives = input.Candidates[index].Where(recipe => recipe.Id != recipes[index].Id);
            var proposed = (Recipe[])recipes.Clone();
            var ordered = alternatives.OrderBy(recipe =>
            {
                proposed[index] = recipe;
                return Score(input, proposed);
            }).Take(5).ToArray();
            return new MealPlanItem(meal, recipes[index], ordered);
        }).ToArray();

        var required = Required(input, recipes);
        var shopping = catalog.Products.Where(product => required.ContainsKey(product.Id)).Select(product =>
        {
            var quantity = required[product.Id];
            var stock = input.Stock.GetValueOrDefault(product.Id);
            return new Purchase(product, quantity, stock, Math.Max(0, quantity - stock));
        }).Where(purchase => purchase.ToBuy > 0).ToArray();
        return new Plan(input.Portions, meals, shopping);
    }

    private static Dictionary<int, decimal> Required(Input input, Recipe[] recipes) => recipes
        .SelectMany(recipe => recipe.Ingredients)
        .GroupBy(ingredient => ingredient.ProductId)
        .ToDictionary(group => group.Key, group => group.Sum(ingredient => ingredient.Amount) * input.Portions);

    private sealed record Input(string[] Meals, int Portions, Dictionary<int, decimal> Stock,
        HashSet<int> Preferred, Recipe[][] Candidates);
}
