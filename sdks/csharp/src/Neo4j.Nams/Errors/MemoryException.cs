namespace Neo4j.Nams.Errors;

/// <summary>Base exception for all memory client errors.</summary>
public class MemoryException : Exception
{
    public MemoryException(string message) : base(message) { }
    public MemoryException(string message, Exception innerException) : base(message, innerException) { }
}

/// <summary>Thrown when an HTTP request to the memory service fails.</summary>
public class TransportException : MemoryException
{
    public int? StatusCode { get; }
    public string? ResponseBody { get; }

    /// <summary>The NAMS error code, such as <c>database_busy</c>.</summary>
    public string? Code { get; init; }

    /// <summary>
    /// The <c>Retry-After</c> header, when given in seconds. Null when there is
    /// none, or when it is an HTTP date.
    /// </summary>
    public TimeSpan? RetryAfter { get; init; }

    public TransportException(string message, int? statusCode = null, string? responseBody = null)
        : base(message)
    {
        StatusCode = statusCode;
        ResponseBody = responseBody;
    }
}

/// <summary>Thrown when the service rejects the request as malformed (400).</summary>
public class BadRequestException : TransportException
{
    public BadRequestException(string message, int? statusCode = null, string? responseBody = null)
        : base(message, statusCode, responseBody) { }
}

/// <summary>Thrown when a limit is above the most the service returns (400 <c>invalid_limit</c>).</summary>
public class InvalidLimitException : BadRequestException
{
    /// <summary>The largest limit the service accepts.</summary>
    public int? Max { get; init; }

    public InvalidLimitException(string message, int? statusCode = null, string? responseBody = null)
        : base(message, statusCode, responseBody) { }
}

/// <summary>Thrown when the request conflicts with the current state (409).</summary>
public class ConflictException : TransportException
{
    public ConflictException(string message, int? statusCode = null, string? responseBody = null)
        : base(message, statusCode, responseBody) { }
}

/// <summary>Thrown when the request is well formed but cannot be applied (422).</summary>
public class UnprocessableEntityException : TransportException
{
    public UnprocessableEntityException(string message, int? statusCode = null, string? responseBody = null)
        : base(message, statusCode, responseBody) { }
}

/// <summary>Thrown when the workspace's own database fails (424).</summary>
public class ExternalDatabaseException : TransportException
{
    public ExternalDatabaseException(string message, int? statusCode = null, string? responseBody = null)
        : base(message, statusCode, responseBody) { }
}

/// <summary>Thrown when there are too many requests (429).</summary>
public class RateLimitException : TransportException
{
    public RateLimitException(string message, int? statusCode = null, string? responseBody = null)
        : base(message, statusCode, responseBody) { }
}

/// <summary>Thrown when the service cannot take the request now (503).</summary>
public class ServiceUnavailableException : TransportException
{
    public ServiceUnavailableException(string message, int? statusCode = null, string? responseBody = null)
        : base(message, statusCode, responseBody) { }
}

/// <summary>Thrown when the client cannot connect to the memory service.</summary>
public class ConnectionException : MemoryException
{
    public ConnectionException(string message) : base(message) { }
    public ConnectionException(string message, Exception innerException) : base(message, innerException) { }
}

/// <summary>Thrown when authentication fails (401/403).</summary>
public class AuthenticationException : MemoryException
{
    public int? StatusCode { get; }
    public string? ResponseBody { get; }

    public AuthenticationException(string message, int? statusCode = null, string? responseBody = null)
        : base(message)
    {
        StatusCode = statusCode;
        ResponseBody = responseBody;
    }
}

/// <summary>Thrown when the credentials are valid but may not do this (403).</summary>
public class ForbiddenException : AuthenticationException
{
    public ForbiddenException(string message, int? statusCode = null, string? responseBody = null)
        : base(message, statusCode, responseBody) { }
}

/// <summary>Thrown when a requested resource is not found.</summary>
public class NotFoundException : MemoryException
{
    public NotFoundException(string message) : base(message) { }
}

/// <summary>Thrown when request validation fails.</summary>
public class ValidationException : MemoryException
{
    public ValidationException(string message) : base(message) { }
}
