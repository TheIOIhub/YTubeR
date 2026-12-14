package io.github.theioihub.ytuber.ui.extensions

import io.github.theioihub.ytuber.api.obj.Comment

fun List<Comment>.filterNonEmptyComments(): List<Comment> {
    return filter { !it.commentText.isNullOrEmpty() }
}
