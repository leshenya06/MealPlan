namespace MealPlan;

internal static class MealTypes
{
    public static readonly string[] All = ["breakfast", "lunch", "snack", "dinner"];
}

public sealed record Product(int Id, string Name, string Unit);
public sealed record Ingredient(int ProductId, decimal Amount);
public sealed record Recipe(int Id, string Name, string[] Meals, string Instructions, Ingredient[] Ingredients);

public sealed record Catalog(Product[] Products, Recipe[] Recipes)
{
    public static Catalog Demo { get; } = new(
        [
            new(1, "Картофель", "г"), new(2, "Яйцо", "шт."), new(3, "Молоко", "мл"),
            new(4, "Овсяные хлопья", "г"), new(5, "Яблоко", "г"), new(6, "Морковь", "г"),
            new(7, "Лук", "г"), new(8, "Растительное масло", "мл"), new(9, "Творог", "г"),
            new(10, "Рис", "г"), new(11, "Гречка", "г"), new(12, "Огурец", "г")
        ],
        [
            new(1, "Овсяная каша с яблоком", ["breakfast"], "Сварить хлопья на молоке по инструкции. Добавить нарезанное яблоко.",
                [new(4, 50), new(3, 180), new(5, 80)]),
            new(2, "Омлет с картофелем", ["breakfast", "dinner"], "Отварить картофель, нарезать и залить взбитым яйцом с молоком. Готовить под крышкой до схватывания яйца.",
                [new(1, 150), new(2, 2), new(3, 40), new(8, 5)]),
            new(3, "Картофельный суп", ["lunch"], "Нарезать овощи. Варить в воде до мягкости картофеля.",
                [new(1, 200), new(6, 60), new(7, 40)]),
            new(4, "Гречка с морковью", ["lunch", "dinner"], "Сварить гречку. Потушить тёртую морковь и лук с маслом, затем смешать с гречкой.",
                [new(11, 80), new(6, 70), new(7, 40), new(8, 5)]),
            new(5, "Творог с яблоком", ["snack", "breakfast"], "Нарезать яблоко и перемешать с творогом.",
                [new(9, 150), new(5, 100)]),
            new(6, "Салат из яблока и моркови", ["snack"], "Натереть яблоко и морковь. Заправить небольшим количеством масла.",
                [new(5, 120), new(6, 80), new(8, 5)]),
            new(7, "Запечённый картофель с огурцом", ["dinner"], "Нарезать картофель, смешать с маслом и запечь при 200 °C до мягкости. Подать с нарезанным огурцом.",
                [new(1, 250), new(8, 10), new(12, 100)]),
            new(8, "Рис с морковью и яйцом", ["lunch", "dinner"], "Сварить рис. Потушить морковь, добавить взбитое яйцо и готовить до схватывания. Смешать с рисом.",
                [new(10, 80), new(6, 70), new(2, 1), new(8, 5)])
        ]);
}
