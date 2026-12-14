using MenuScore = (int Repeats, long History, decimal StockCoverage, int Purchases, int Preferences);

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
    private const int BeamWidth = 16;
    private const int ImprovementPasses = 3;
    private static readonly IComparer<MenuScore> WorstFirst =
        Comparer<MenuScore>.Create(static (left, right) => right.CompareTo(left));

    public Plan Generate(PlanRequest request)
    {
        var input = Validate(request);
        var amounts = new Dictionary<int, decimal>();
        var best = SearchBeam(input, amounts);
        Improve(input, best, amounts);
        return Render(input, best.Recipes, amounts);
    }

    private ScoredMenu SearchBeam(Input input, Dictionary<int, decimal> amounts)
    {
        ScoredMenu[] candidates = [new([], default)];
        var buffer = new Recipe[input.Meals.Length];
        for (var meal = 0; meal < input.Meals.Length; meal++)
        {
            var best = new PriorityQueue<ScoredMenu, MenuScore>(BeamWidth, WorstFirst);
            foreach (var candidate in candidates)
            {
                candidate.Recipes.CopyTo(buffer, 0);
                foreach (var recipe in input.Candidates[meal])
                {
                    buffer[meal] = recipe;
                    var partial = buffer.AsSpan(0, meal + 1);
                    var score = Score(input, partial, amounts);
                    if (best.Count == BeamWidth)
                    {
                        best.TryPeek(out _, out var worst);
                        if (score.CompareTo(worst) >= 0) continue;
                        best.Dequeue();
                    }
                    best.Enqueue(new ScoredMenu(partial.ToArray(), score), score);
                }
            }
            candidates = best.UnorderedItems.Select(item => item.Element).OrderBy(item => item.Score).ToArray();
        }
        return candidates[0];
    }

    private void Improve(Input input, ScoredMenu menu, Dictionary<int, decimal> amounts)
    {
        var recipes = menu.Recipes;
        var bestScore = menu.Score;
        for (var pass = 0; pass < ImprovementPasses; pass++)
        {
            var improved = false;
            for (var meal = 0; meal < recipes.Length; meal++)
            {
                var current = recipes[meal];
                var best = current;
                foreach (var option in input.Candidates[meal])
                {
                    if (option.Id == current.Id) continue;
                    recipes[meal] = option;
                    var score = Score(input, recipes, amounts);
                    if (score.CompareTo(bestScore) >= 0) continue;
                    bestScore = score;
                    best = option;
                    improved = true;
                }
                recipes[meal] = best;
            }
            if (!improved) break;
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

        return Render(input, recipes, new Dictionary<int, decimal>());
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

    private MenuScore Score(Input input, ReadOnlySpan<Recipe> recipes, Dictionary<int, decimal> amounts)
    {
        SumIngredients(recipes, amounts);
        var repeats = 0;
        long history = 0;
        for (var i = 0; i < recipes.Length; i++)
        {
            var id = recipes[i].Id;
            history += historyPenalties?.GetValueOrDefault(id) ?? 0;
            for (var previous = 0; previous < i; previous++)
                if (recipes[previous].Id == id)
                {
                    repeats++;
                    break;
                }
        }

        decimal coverage = 0;
        var purchases = 0;
        var preferences = 0;
        foreach (var (id, perPortion) in amounts)
        {
            var required = perPortion * input.Portions;
            var stock = input.Stock.GetValueOrDefault(id);
            coverage += Math.Min(required, stock) / required;
            if (required > stock) purchases++;
            if (input.Preferred.Contains(id)) preferences++;
        }
        return (repeats, history, amounts.Count == 0 ? 0 : -coverage / amounts.Count, purchases, -preferences);
    }

    private Plan Render(Input input, Recipe[] recipes, Dictionary<int, decimal> amounts)
    {
        var meals = input.Meals.Select((meal, index) =>
        {
            var alternatives = input.Candidates[index].Where(recipe => recipe.Id != recipes[index].Id);
            var proposed = (Recipe[])recipes.Clone();
            var ordered = alternatives.OrderBy(recipe =>
            {
                proposed[index] = recipe;
                return Score(input, proposed, amounts);
            }).Take(5).ToArray();
            return new MealPlanItem(meal, recipes[index], ordered);
        }).ToArray();

        SumIngredients(recipes, amounts);
        var shopping = catalog.Products.Where(product => amounts.ContainsKey(product.Id)).Select(product =>
        {
            var quantity = amounts[product.Id] * input.Portions;
            var stock = input.Stock.GetValueOrDefault(product.Id);
            return new Purchase(product, quantity, stock, Math.Max(0, quantity - stock));
        }).Where(purchase => purchase.ToBuy > 0).ToArray();
        return new Plan(input.Portions, meals, shopping);
    }

    private static void SumIngredients(ReadOnlySpan<Recipe> recipes, Dictionary<int, decimal> amounts)
    {
        amounts.Clear();
        foreach (var recipe in recipes)
            foreach (var ingredient in recipe.Ingredients)
                amounts[ingredient.ProductId] = amounts.GetValueOrDefault(ingredient.ProductId) + ingredient.Amount;
    }

    private sealed record ScoredMenu(Recipe[] Recipes, MenuScore Score);
    private sealed record Input(string[] Meals, int Portions, Dictionary<int, decimal> Stock,
        HashSet<int> Preferred, Recipe[][] Candidates);
}
