using Microsoft.EntityFrameworkCore;

namespace MealPlan;

internal static class CatalogPersistence
{
    internal static void AddPostgresCatalog(this IServiceCollection services, string connection)
    {
        services.AddDbContext<CatalogDatabase>(options => options.UseNpgsql(connection));
        services.AddScoped(provider => provider.GetRequiredService<CatalogDatabase>().Load());
    }

    internal static async Task InitializePostgresCatalogAsync(this WebApplication app)
    {
        await using var scope = app.Services.CreateAsyncScope();
        await scope.ServiceProvider.GetRequiredService<CatalogDatabase>().Database.EnsureCreatedAsync();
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

    public Catalog Load()
    {
        var products = Products.AsNoTracking().OrderBy(product => product.Id).ToArray();
        var ingredients = Ingredients.AsNoTracking().ToLookup(row => row.RecipeId);
        var recipes = Recipes.AsNoTracking().OrderBy(row => row.Id).AsEnumerable()
            .Select(row => new Recipe(row.Id, row.Name, row.Meals, row.Instructions,
                ingredients[row.Id].Select(item => new Ingredient(item.ProductId, item.Amount)).ToArray()))
            .ToArray();
        return new(products, recipes);
    }

    public sealed record RecipeRow(int Id, string Name, string[] Meals, string Instructions);
    public sealed record IngredientRow(int RecipeId, int ProductId, decimal Amount);
}
