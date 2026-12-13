using Microsoft.EntityFrameworkCore;

namespace MealPlan;

internal static class CatalogPersistence
{
    internal static void AddPostgresCatalog(this IServiceCollection services, string connection)
    {
        services.AddDbContext<CatalogDatabase>(options => options.UseNpgsql(connection));
        services.AddScoped<ICatalogStore, PostgresCatalogStore>();
    }

    internal static async Task InitializePostgresCatalogAsync(this WebApplication app)
    {
        await using var scope = app.Services.CreateAsyncScope();
        var database = scope.ServiceProvider.GetRequiredService<CatalogDatabase>();
        await database.Database.EnsureCreatedAsync();
        await CatalogExpansion.ApplyAsync(database);
    }
}

internal sealed class CatalogDatabase(DbContextOptions<CatalogDatabase> options) : DbContext(options)
{
    public DbSet<Product> Products => Set<Product>();
    public DbSet<RecipeRow> Recipes => Set<RecipeRow>();
    public DbSet<IngredientRow> Ingredients => Set<IngredientRow>();

    protected override void OnModelCreating(ModelBuilder builder)
    {
        builder.Entity<Product>().HasData(Catalog.Demo.Products);
        builder.Entity<RecipeRow>().HasData(Catalog.Demo.Recipes.Select(recipe =>
            new RecipeRow(recipe.Id, recipe.Name, recipe.Meals, recipe.Instructions)));
        builder.Entity<IngredientRow>().HasKey(row => new { row.RecipeId, row.ProductId });
        builder.Entity<IngredientRow>().HasOne<RecipeRow>().WithMany().HasForeignKey(row => row.RecipeId);
        builder.Entity<IngredientRow>().HasOne<Product>().WithMany().HasForeignKey(row => row.ProductId);
        builder.Entity<IngredientRow>().HasData(Catalog.Demo.Recipes.SelectMany(recipe =>
            recipe.Ingredients.Select(ingredient => new IngredientRow(recipe.Id, ingredient.ProductId, ingredient.Amount))));
    }

    public sealed record RecipeRow(int Id, string Name, string[] Meals, string Instructions);
    public sealed record IngredientRow(int RecipeId, int ProductId, decimal Amount);
}

internal sealed class PostgresCatalogStore(CatalogDatabase database) : ICatalogStore
{
    public async Task<Product> CreateProductAsync(Product product, CancellationToken cancellationToken)
    {
        var row = database.Products.Add(product with { Id = 0 });
        await database.SaveChangesAsync(cancellationToken);
        return row.Entity;
    }

    public async Task<bool> UpdateProductAsync(Product product, CancellationToken cancellationToken)
    {
        await using var transaction = await database.Database.BeginTransactionAsync(cancellationToken);
        var previous = await database.Products
            .FromSqlInterpolated($$"""SELECT * FROM "Products" WHERE "Id" = {{product.Id}} FOR UPDATE""")
            .SingleOrDefaultAsync(cancellationToken);
        if (previous is null) return false;
        if (previous.Unit != product.Unit &&
            await database.Ingredients.AnyAsync(i => i.ProductId == product.Id, cancellationToken))
            throw new CatalogConflictException("Единицу измерения ингредиента в рецептах изменить нельзя.");
        database.Entry(previous).CurrentValues.SetValues(product);
        await database.SaveChangesAsync(cancellationToken);
        await transaction.CommitAsync(cancellationToken);
        return true;
    }

    public async Task<bool> DeleteProductAsync(int id, CancellationToken cancellationToken)
    {
        await using var transaction = await database.Database.BeginTransactionAsync(cancellationToken);
        var product = await database.Products
            .FromSqlInterpolated($$"""SELECT * FROM "Products" WHERE "Id" = {{id}} FOR UPDATE""")
            .SingleOrDefaultAsync(cancellationToken);
        if (product is null) return false;
        if (await database.Ingredients.AnyAsync(i => i.ProductId == id, cancellationToken))
            throw new CatalogConflictException("Ингредиент используется в рецептах. Сначала измените их состав.");
        database.Products.Remove(product);
        await database.SaveChangesAsync(cancellationToken);
        await transaction.CommitAsync(cancellationToken);
        return true;
    }

    public async Task<Catalog> LoadAsync(CancellationToken cancellationToken)
    {
        await using var transaction = await database.Database.BeginTransactionAsync(
            System.Data.IsolationLevel.RepeatableRead, cancellationToken);
        var products = await database.Products.AsNoTracking().OrderBy(product => product.Id)
            .ToArrayAsync(cancellationToken);

        var rows = await (from recipe in database.Recipes.AsNoTracking()
                          join ingredient in database.Ingredients.AsNoTracking() on recipe.Id equals ingredient.RecipeId
                              into recipeIngredients
                          from ingredient in recipeIngredients.DefaultIfEmpty()
                          orderby recipe.Id
                          select new { Recipe = recipe, Ingredient = ingredient }).ToArrayAsync(cancellationToken);

        var recipes = rows.GroupBy(row => row.Recipe.Id).Select(group =>
        {
            var recipe = group.First().Recipe;
            var ingredients = group.Where(row => row.Ingredient != null)
                .Select(row => new Ingredient(row.Ingredient!.ProductId, row.Ingredient.Amount)).ToArray();
            return new Recipe(recipe.Id, recipe.Name, recipe.Meals, recipe.Instructions, ingredients);
        }).ToArray();

        await transaction.CommitAsync(cancellationToken);
        return new Catalog(products, recipes);
    }

    public async Task<Recipe> CreateAsync(Recipe recipe, CancellationToken cancellationToken)
    {
        await using var transaction = await database.Database.BeginTransactionAsync(cancellationToken);
        var row = database.Recipes.Add(new CatalogDatabase.RecipeRow(
            0, recipe.Name, recipe.Meals, recipe.Instructions));
        await database.SaveChangesAsync(cancellationToken);

        database.Ingredients.AddRange(recipe.Ingredients.Select(item =>
            new CatalogDatabase.IngredientRow(row.Entity.Id, item.ProductId, item.Amount)));
        await database.SaveChangesAsync(cancellationToken);
        await transaction.CommitAsync(cancellationToken);

        return recipe with { Id = row.Entity.Id };
    }

    public async Task<bool> UpdateAsync(Recipe recipe, CancellationToken cancellationToken)
    {
        await using var transaction = await database.Database.BeginTransactionAsync(cancellationToken);
        // Keep edits to the recipe and its ingredient rows serialized on the recipe lock.
        var existing = await database.Recipes
            .FromSqlInterpolated($$"""SELECT * FROM "Recipes" WHERE "Id" = {{recipe.Id}} FOR UPDATE""")
            .SingleOrDefaultAsync(cancellationToken);
        if (existing is null)
            return false;

        database.Entry(existing).CurrentValues.SetValues(
            new CatalogDatabase.RecipeRow(recipe.Id, recipe.Name, recipe.Meals, recipe.Instructions));
        var stored = await database.Ingredients.Where(item => item.RecipeId == recipe.Id)
            .ToDictionaryAsync(item => item.ProductId, cancellationToken);
        var requested = recipe.Ingredients.ToDictionary(item => item.ProductId);
        database.Ingredients.RemoveRange(stored.Values.Where(item => !requested.ContainsKey(item.ProductId)));
        foreach (var item in requested.Values)
        {
            var row = new CatalogDatabase.IngredientRow(recipe.Id, item.ProductId, item.Amount);
            if (stored.TryGetValue(item.ProductId, out var previous))
                database.Entry(previous).CurrentValues.SetValues(row);
            else
                database.Ingredients.Add(row);
        }
        await database.SaveChangesAsync(cancellationToken);
        await transaction.CommitAsync(cancellationToken);
        return true;
    }

    public async Task<bool> DeleteAsync(int id, CancellationToken cancellationToken)
    {
        var affected = await database.Recipes.Where(recipe => recipe.Id == id)
            .ExecuteDeleteAsync(cancellationToken);
        return affected > 0;
    }
}
