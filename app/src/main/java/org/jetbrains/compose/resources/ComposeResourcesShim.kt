package org.jetbrains.compose.resources

import androidx.annotation.ArrayRes
import androidx.annotation.DrawableRes
import androidx.annotation.FontRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource as androidPainterResource
import androidx.compose.ui.res.stringArrayResource as androidStringArrayResource
import androidx.compose.ui.res.stringResource as androidStringResource
import androidx.compose.ui.res.vectorResource as androidVectorResource
import androidx.compose.ui.text.font.Font as AndroidFont
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight

@JvmInline
value class StringResource(@StringRes val resId: Int)

@JvmInline
value class StringArrayResource(@ArrayRes val resId: Int)

@JvmInline
value class DrawableResource(@DrawableRes val resId: Int)

@JvmInline
value class FontResource(@FontRes val resId: Int)

@Composable
fun stringResource(resource: StringResource): String =
    androidStringResource(resource.resId)

@Composable
fun stringResource(resource: StringResource, vararg formatArgs: Any): String =
    androidStringResource(resource.resId, *formatArgs)

@Composable
fun stringArrayResource(resource: StringArrayResource): List<String> =
    androidStringArrayResource(resource.resId).toList()

@Composable
fun painterResource(resource: DrawableResource): Painter =
    androidPainterResource(resource.resId)

@Composable
fun vectorResource(resource: DrawableResource): ImageVector =
    ImageVector.androidVectorResource(resource.resId)

@Composable
fun Font(
    resource: FontResource,
    weight: FontWeight = FontWeight.Normal,
    style: FontStyle = FontStyle.Normal,
): androidx.compose.ui.text.font.Font =
    AndroidFont(resId = resource.resId, weight = weight, style = style)
