package com.flashsale.order.dto.response;

/** Lets a service dictate the exact HTTP status the controller should return - needed so an idempotent
 *  replay reproduces the original response code (e.g. 201) rather than always defaulting to 200. */
public record ApiResult<T>(T body, int status) {
}
