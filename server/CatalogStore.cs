namespace MealPlan;

public interface ICatalogStore
{
    Task<Product> CreateProductAsync(Product product, CancellationToken cancellationToken);
    Task<bool> UpdateProductAsync(Product product, CancellationToken cancellationToken);
    Task<bool> DeleteProductAsync(int id, CancellationToken cancellationToken);
    Task<Catalog> LoadAsync(CancellationToken cancellationToken);
    Task<Recipe> CreateAsync(Recipe recipe, CancellationToken cancellationToken);
    Task<bool> UpdateAsync(Recipe recipe, CancellationToken cancellationToken);
    Task<bool> DeleteAsync(int id, CancellationToken cancellationToken);
}

internal sealed class DemoCatalogStore : ICatalogStore
{
    private readonly object gate = new();
    private readonly Dictionary<int, Recipe> recipes = Catalog.Demo.Recipes.ToDictionary(recipe => recipe.Id);
    private readonly Dictionary<int, Product> products = Catalog.Demo.Products.ToDictionary(product => product.Id);
    private int nextProductId = Catalog.Demo.Products.Max(product => product.Id) + 1;
    private int nextId = Catalog.Demo.Recipes.Max(recipe => recipe.Id) + 1;

    public Task<Product> CreateProductAsync(Product product, CancellationToken cancellationToken)
    {
        lock (gate)
        {
            var created = product with { Id = nextProductId++ };
            products.Add(created.Id, created);
            return Task.FromResult(created);
        }
    }

    public Task<bool> UpdateProductAsync(Product product, CancellationToken cancellationToken)
    {
        lock (gate)
        {
            if (!products.TryGetValue(product.Id, out var previous)) return Task.FromResult(false);
            if (previous.Unit != product.Unit && recipes.Values.Any(r => r.Ingredients.Any(i => i.ProductId == product.Id)))
                throw new CatalogConflictException("Единицу измерения ингредиента в рецептах изменить нельзя.");
            products[product.Id] = product;
            return Task.FromResult(true);
        }
    }

    public Task<bool> DeleteProductAsync(int id, CancellationToken cancellationToken)
    {
        lock (gate)
        {
            if (recipes.Values.Any(r => r.Ingredients.Any(i => i.ProductId == id)))
                throw new CatalogConflictException("Ингредиент используется в рецептах. Сначала измените их состав.");
            return Task.FromResult(products.Remove(id));
        }
    }

    public Task<Catalog> LoadAsync(CancellationToken cancellationToken)
    {
        lock (gate)
            return Task.FromResult(new Catalog(products.Values.OrderBy(p => p.Id).ToArray(), recipes.Values.OrderBy(r => r.Id).ToArray()));
    }

    public Task<Recipe> CreateAsync(Recipe recipe, CancellationToken cancellationToken)
    {
        lock (gate)
        {
            CheckProducts(recipe);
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

            CheckProducts(recipe);
            recipes[recipe.Id] = recipe;
            return Task.FromResult(true);
        }
    }

    private void CheckProducts(Recipe recipe)
    {
        if (recipe.Ingredients.Any(i => !products.ContainsKey(i.ProductId)))
            throw new CatalogConflictException("Каталог ингредиентов изменился. Обновите страницу.");
    }

    public Task<bool> DeleteAsync(int id, CancellationToken cancellationToken)
    {
        lock (gate)
            return Task.FromResult(recipes.Remove(id));
    }
}

public sealed class CatalogConflictException(string message) : Exception(message);
