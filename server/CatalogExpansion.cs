#if WITH_POSTGRES
using Microsoft.EntityFrameworkCore;

namespace MealPlan;

internal static class CatalogExpansion
{
    internal static async Task ApplyAsync(CatalogDatabase database)
    {
        await using var transaction = await database.Database.BeginTransactionAsync();
        await database.Database.ExecuteSqlRawAsync("SELECT pg_advisory_xact_lock(48701932)");
        await database.Database.ExecuteSqlRawAsync("""
            CREATE TABLE IF NOT EXISTS "CatalogUpdates" ("Name" text PRIMARY KEY);
            """);
        var alreadyApplied = await database.Database.SqlQueryRaw<bool>("""
            SELECT EXISTS (SELECT 1 FROM "CatalogUpdates" WHERE "Name" = 'expanded-menu-v1') AS "Value"
            """).SingleAsync();
        if (alreadyApplied) return;

        var products = await database.Products.ToArrayAsync();
        var byNameAndUnit = products.GroupBy(p => (p.Name.ToUpperInvariant(), p.Unit))
            .ToDictionary(group => group.Key, group => group.First());
        var mapped = new Dictionary<int, Product>();
        var recipes = await database.Recipes.Select(r => r.Name).ToArrayAsync();
        var existingNames = recipes.ToHashSet(StringComparer.OrdinalIgnoreCase);
        var additions = Catalog.Expansion.Recipes.Where(recipe => !existingNames.Contains(recipe.Name)).ToArray();
        var usedIds = additions.SelectMany(r => r.Ingredients).Select(i => i.ProductId).ToHashSet();
        foreach (var template in Catalog.Demo.Products.Where(product => usedIds.Contains(product.Id)))
        {
            var key = (template.Name.ToUpperInvariant(), template.Unit);
            if (!byNameAndUnit.TryGetValue(key, out var product))
            {
                product = template with { Id = 0 };
                database.Products.Add(product);
                byNameAndUnit[key] = product;
            }
            mapped.Add(template.Id, product);
        }

        var rows = additions.Select(recipe => (Recipe: recipe, Row: new CatalogDatabase.RecipeRow(
            0, recipe.Name, recipe.Meals, recipe.Instructions))).ToArray();
        database.Recipes.AddRange(rows.Select(pair => pair.Row));
        await database.SaveChangesAsync();
        database.Ingredients.AddRange(rows.SelectMany(pair => pair.Recipe.Ingredients.Select(item =>
            new CatalogDatabase.IngredientRow(pair.Row.Id, mapped[item.ProductId].Id, item.Amount))));
        await database.SaveChangesAsync();
        await database.Database.ExecuteSqlRawAsync("""INSERT INTO "CatalogUpdates" ("Name") VALUES ('expanded-menu-v1')""");
        await transaction.CommitAsync();
    }
}
#endif
