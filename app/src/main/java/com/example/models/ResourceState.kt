package com.example.models

sealed class ResourceState<out T> {
    data object Loading : ResourceState<Nothing>()
    data class Ready<T>(val data: T) : ResourceState<T>()
    data class Empty(val message: String) : ResourceState<Nothing>()
    data class Unavailable(val reason: String) : ResourceState<Nothing>()
    data class Error(val message: String, val recoverable: Boolean = true) : ResourceState<Nothing>()
    data class Recovering(val statusMessage: String) : ResourceState<Nothing>()
}
