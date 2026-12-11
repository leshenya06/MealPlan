namespace MealPlan;

public interface ICatalogStore
{
    Task<Catalog> LoadAsync(CancellationToken cancellationToken);
    Task<Recipe> CreateAsync(Recipe recipe, CancellationToken cancellationToken);
    Task<bool> UpdateAsync(Recipe recipe, CancellationToken cancellationToken);
    Task<bool> DeleteAsync(int id, CancellationToken cancellationToken);
}

internal sealed class DemoCatalogStore : ICatalogStore
{
    private readonly object gate = new();
    private readonly Dictionary<int, Recipe> recipes = Catalog.Demo.Recipes.ToDictionary(recipe => recipe.Id);
    private int nextId = Catalog.Demo.Recipes.Max(recipe => recipe.Id) + 1;

    public Task<Catalog> LoadAsync(CancellationToken cancellationToken)
    {
        lock (gate)
            return Task.FromResult(new Catalog(Catalog.Demo.Products, recipes.Values.OrderBy(r => r.Id).ToArray()));
    }

    public Task<Recipe> CreateAsync(Recipe recipe, CancellationToken cancellationToken)
    {
        lock (gate)
        {
            var created = recipe with { Id = nextId++ };
            recipes.Add(created.Id, created);
            return Task.FromResult(created);
        }
    }

    public Task<bool> UpdateAsync(Recipe recipe, CancellationToken cancellationToken)
    {
        lock (gate)
        {
            if (!recipes.ContainsKey(recipe.Id))
                return Task.FromResult(false);

            recipes[recipe.Id] = recipe;
            return Task.FromResult(true);
        }
    }

    public Task<bool> DeleteAsync(int id, CancellationToken cancellationToken)
    {
        lock (gate)
            return Task.FromResult(recipes.Remove(id));
    }
}
