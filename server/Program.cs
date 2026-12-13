using System.Net.Sockets;
using MealPlan;

var builder = WebApplication.CreateBuilder(args);
var connection = builder.Configuration.GetConnectionString("Catalog");
builder.Services.AddControllers();
builder.Services.AddSingleton<ICatalogStore, DemoCatalogStore>();
#if WITH_POSTGRES
if (!string.IsNullOrWhiteSpace(connection))
    builder.Services.AddPostgresCatalog(connection);
#else
if (!string.IsNullOrWhiteSpace(connection))
    throw new InvalidOperationException("Сервер собран без поддержки PostgreSQL.");
#endif

var app = builder.Build();
app.UseExceptionHandler(error => error.Run(context =>
{
    var exception = context.Features.Get<Microsoft.AspNetCore.Diagnostics.IExceptionHandlerFeature>()?.Error;
    if (exception is CatalogConflictException)
        return Results.Problem(title: exception.Message, statusCode: 409).ExecuteAsync(context);
#if WITH_POSTGRES
    if (exception is Microsoft.EntityFrameworkCore.DbUpdateException
        { InnerException: Npgsql.PostgresException { SqlState: "23503" } })
        return Results.Problem(title: "Каталог ингредиентов изменился. Обновите страницу.", statusCode: 409)
            .ExecuteAsync(context);
#endif
    return Results.Problem(title: "Внутренняя ошибка сервера.").ExecuteAsync(context);
}));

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

app.MapControllers();
await app.RunAsync();
return 0;
