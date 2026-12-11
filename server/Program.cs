using System.Net.Sockets;
using MealPlan;

var builder = WebApplication.CreateBuilder(args);
var connection = builder.Configuration.GetConnectionString("Catalog");
builder.Services.AddSingleton(Catalog.Demo);
#if WITH_POSTGRES
if (!string.IsNullOrWhiteSpace(connection))
    builder.Services.AddPostgresCatalog(connection);
#else
if (!string.IsNullOrWhiteSpace(connection))
    throw new InvalidOperationException("Сервер собран без поддержки PostgreSQL.");
#endif

var app = builder.Build();
app.UseExceptionHandler(error => error.Run(context =>
    Results.Problem(title: "Внутренняя ошибка сервера.").ExecuteAsync(context)));

#if WITH_POSTGRES
if (!string.IsNullOrWhiteSpace(connection))
{
    try
    {
        await app.InitializePostgresCatalogAsync();
    }
    catch (Exception exception) when (exception.GetBaseException() is SocketException
        { SocketErrorCode: SocketError.ConnectionRefused })
    {
        app.Logger.LogCritical(
            "PostgreSQL не принимает соединение. Запустите PostgreSQL и проверьте хост и порт " +
            "в ConnectionStrings__Catalog. Для запуска с демонстрационным каталогом удалите эту переменную.");
        return 1;
    }
}
#endif

app.MapGet("/health", () => Results.Ok(new { status = "ok" }));
app.MapGet("/api/products", (Catalog catalog) => catalog.Products);
app.MapPost("/api/plan", (PlanRequest request, Catalog catalog) =>
    Run(() => new Planner(catalog).Generate(request)));
app.MapPost("/api/plan/replace", (ReplaceRequest request, Catalog catalog) =>
    Run(() => new Planner(catalog).Replace(request)));

await app.RunAsync();
return 0;

static IResult Run(Func<Plan> action)
{
    try
    {
        return Results.Ok(action());
    }
    catch (PlanException exception)
    {
        return Results.Problem(title: exception.Message, statusCode: exception.StatusCode);
    }
}
