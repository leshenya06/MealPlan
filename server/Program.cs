using System.Net.Sockets;
using MealPlan;
using Microsoft.AspNetCore.Authentication.JwtBearer;
using System.Threading.RateLimiting;
#if WITH_POSTGRES
using Microsoft.EntityFrameworkCore;
#endif

var builder = WebApplication.CreateBuilder(args);
var connection = builder.Configuration.GetConnectionString("Catalog");
builder.Services.AddControllers();
var accounts = new AccountAuthentication(builder.Configuration["Authentication:SigningKey"]);
builder.Services.AddSingleton(accounts);
builder.Services.AddAuthentication(JwtBearerDefaults.AuthenticationScheme).AddJwtBearer(accounts.Configure);
builder.Services.AddAuthorization();
builder.Services.AddRateLimiter(options =>
{
    options.RejectionStatusCode = StatusCodes.Status429TooManyRequests;
    options.AddPolicy("account-entry", context => RateLimitPartition.GetFixedWindowLimiter(
        context.Connection.RemoteIpAddress?.ToString() ?? "local",
        _ => new FixedWindowRateLimiterOptions { PermitLimit = 25, Window = TimeSpan.FromMinutes(1) }));
});
builder.Services.AddSingleton<ICatalogStore, DemoCatalogStore>();
#if WITH_POSTGRES
if (!string.IsNullOrWhiteSpace(connection))
{
    builder.Services.AddPostgresCatalog(connection);
    builder.Services.AddDbContext<AccountDatabase>(options => options.UseNpgsql(connection));
}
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
        await using var scope = app.Services.CreateAsyncScope();
        await scope.ServiceProvider.GetRequiredService<AccountDatabase>().InitializeAsync();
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

app.UseRouting();
app.UseRateLimiter();
app.UseAuthentication();
app.UseAuthorization();
app.MapControllers();
await app.RunAsync();
return 0;
