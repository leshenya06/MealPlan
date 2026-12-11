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

app.MapControllers();
await app.RunAsync();
return 0;
