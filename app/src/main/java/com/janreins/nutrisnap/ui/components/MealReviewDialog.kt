package com.janreins.nutrisnap.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.janreins.nutrisnap.ui.theme.EmeraldContainer
import com.janreins.nutrisnap.ui.theme.EmeraldDark
import com.janreins.nutrisnap.ui.theme.EmeraldPrimary
import com.janreins.nutrisnap.ui.theme.MacroCaloriesColor
import com.janreins.nutrisnap.ui.theme.MacroCarbsColor
import com.janreins.nutrisnap.ui.theme.MacroFatsColor
import com.janreins.nutrisnap.ui.theme.MacroProteinColor
import com.janreins.nutrisnap.ui.viewmodel.ReviewMealState
import kotlin.math.roundToInt

@Composable
fun MealReviewDialog(
    reviewState: ReviewMealState,
    onSave: (
        name: String,
        calories: Int,
        protein: Double,
        carbs: Double,
        fats: Double,
        fiber: Double,
        sugar: Double,
        mealType: String,
        notes: String,
        saveToFavorites: Boolean
    ) -> Unit,
    onDismiss: () -> Unit
) {
    var mealName by remember(reviewState) { mutableStateOf(reviewState.mealName) }
    var mealType by remember(reviewState) { mutableStateOf(reviewState.mealType.ifBlank { "Meal" }) }
    var servingMultiplier by remember(reviewState) { mutableDoubleStateOf(1.0) }
    var caloriesText by remember(reviewState) { mutableStateOf(reviewState.calories.toString()) }
    var proteinText by remember(reviewState) { mutableStateOf(reviewState.protein.roundToInt().toString()) }
    var carbsText by remember(reviewState) { mutableStateOf(reviewState.carbs.roundToInt().toString()) }
    var fatsText by remember(reviewState) { mutableStateOf(reviewState.fats.roundToInt().toString()) }
    var fiberText by remember(reviewState) { mutableStateOf(reviewState.fiber.roundToInt().toString()) }
    var sugarText by remember(reviewState) { mutableStateOf(reviewState.sugar.roundToInt().toString()) }
    var notesText by remember(reviewState) { mutableStateOf(reviewState.notes) }
    var saveToFavorites by remember(reviewState) { mutableStateOf(false) }

    val isEditingExisting = reviewState.id != null
    val mealTypeOptions = listOf("Breakfast", "Lunch", "Dinner", "Snack")
    val multiplierOptions = listOf(0.5 to "0.5x", 1.0 to "1x", 1.5 to "1.5x", 2.0 to "2x")

    fun applyMultiplier(factor: Double) {
        servingMultiplier = factor
        caloriesText = (reviewState.calories * factor).roundToInt().toString()
        proteinText = (reviewState.protein * factor).roundToInt().toString()
        carbsText = (reviewState.carbs * factor).roundToInt().toString()
        fatsText = (reviewState.fats * factor).roundToInt().toString()
        fiberText = (reviewState.fiber * factor).roundToInt().toString()
        sugarText = (reviewState.sugar * factor).roundToInt().toString()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .clip(RoundedCornerShape(28.dp))
                .testTag("meal_review_dialog"),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(EmeraldContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (reviewState.aiEstimated) Icons.Rounded.AutoAwesome else Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = EmeraldPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column {
                            Text(
                                text = if (isEditingExisting) "Edit Meal Entry" else "Review & Save Meal",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (reviewState.aiEstimated) "Analyzed with Gemini AI" else "Manual / Logged Entry",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Provenance & Serving Info Banner
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (reviewState.aiEstimated) EmeraldContainer.copy(alpha = 0.75f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (reviewState.aiEstimated) Icons.Rounded.AutoAwesome else Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = if (reviewState.aiEstimated) EmeraldDark else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (reviewState.aiEstimated) {
                                "Base serving: ${reviewState.servingDescription}. Scale portions or edit macros below."
                            } else {
                                "Adjust meal details, macros, or category before saving."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (reviewState.aiEstimated) EmeraldDark else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Optional Photo Preview
                if (reviewState.photoBitmap != null) {
                    Image(
                        bitmap = reviewState.photoBitmap.asImageBitmap(),
                        contentDescription = "Logged food photo",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(150.dp)
                            .clip(RoundedCornerShape(16.dp)),
                        contentScale = ContentScale.Crop
                    )
                }

                // Serving Multiplier Chips (great for Nutrition Labels and half/double portions)
                if (!isEditingExisting) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Serving Multiplier:",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            multiplierOptions.forEach { (factor, label) ->
                                FilterChip(
                                    selected = servingMultiplier == factor,
                                    onClick = { applyMultiplier(factor) },
                                    label = { Text(label, fontWeight = FontWeight.Bold) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = EmeraldContainer,
                                        selectedLabelColor = EmeraldDark
                                    ),
                                    modifier = Modifier.testTag("serving_multiplier_$label")
                                )
                            }
                        }
                    }
                }

                // Meal Name
                OutlinedTextField(
                    value = mealName,
                    onValueChange = { mealName = it },
                    label = { Text("Meal Name") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("review_meal_name_input"),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = EmeraldPrimary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f)
                    )
                )

                // Meal Category Chips
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Meal Type:",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        mealTypeOptions.forEach { type ->
                            FilterChip(
                                selected = mealType.equals(type, ignoreCase = true),
                                onClick = { mealType = type },
                                label = { Text(type) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = EmeraldContainer,
                                    selectedLabelColor = EmeraldDark
                                )
                            )
                        }
                    }
                }

                // Total Calories
                OutlinedTextField(
                    value = caloriesText,
                    onValueChange = { caloriesText = it.filter { c -> c.isDigit() } },
                    label = { Text("Calories (kcal)") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.LocalFireDepartment,
                            contentDescription = null,
                            tint = MacroCaloriesColor
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("review_calories_input"),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MacroCaloriesColor,
                        unfocusedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f)
                    )
                )

                // Core Macros (Protein, Carbs, Fats)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = proteinText,
                        onValueChange = { proteinText = it.filter { c -> c.isDigit() || c == '.' } },
                        label = { Text("Protein (g)") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.FitnessCenter,
                                contentDescription = null,
                                tint = MacroProteinColor,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("review_protein_input"),
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MacroProteinColor,
                            unfocusedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f)
                        )
                    )

                    OutlinedTextField(
                        value = carbsText,
                        onValueChange = { carbsText = it.filter { c -> c.isDigit() || c == '.' } },
                        label = { Text("Carbs (g)") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Grain,
                                contentDescription = null,
                                tint = MacroCarbsColor,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("review_carbs_input"),
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MacroCarbsColor,
                            unfocusedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f)
                        )
                    )

                    OutlinedTextField(
                        value = fatsText,
                        onValueChange = { fatsText = it.filter { c -> c.isDigit() || c == '.' } },
                        label = { Text("Fats (g)") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Opacity,
                                contentDescription = null,
                                tint = MacroFatsColor,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("review_fats_input"),
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MacroFatsColor,
                            unfocusedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f)
                        )
                    )
                }

                // Fiber & Sugar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = fiberText,
                        onValueChange = { fiberText = it.filter { c -> c.isDigit() || c == '.' } },
                        label = { Text("Fiber (g)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    )

                    OutlinedTextField(
                        value = sugarText,
                        onValueChange = { sugarText = it.filter { c -> c.isDigit() || c == '.' } },
                        label = { Text("Sugar (g)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    )
                }

                // Notes
                OutlinedTextField(
                    value = notesText,
                    onValueChange = { notesText = it },
                    label = { Text("Portion Notes & Ingredients") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.EditNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = EmeraldPrimary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f)
                    ),
                    minLines = 2,
                    maxLines = 4
                )

                // Save to Favorites Toggle Chip (for quick future 1-tap re-log)
                if (!isEditingExisting) {
                    FilterChip(
                        selected = saveToFavorites,
                        onClick = { saveToFavorites = !saveToFavorites },
                        label = { Text("Also save to Favorites for 1-tap re-log", fontWeight = FontWeight.SemiBold) },
                        leadingIcon = {
                            Icon(
                                imageVector = if (saveToFavorites) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = null,
                                tint = if (saveToFavorites) MacroFatsColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = EmeraldContainer,
                            selectedLabelColor = EmeraldDark
                        ),
                        modifier = Modifier.testTag("save_to_favorites_chip")
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                // Action Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Cancel")
                    }

                    Button(
                        onClick = {
                            val cals = caloriesText.toIntOrNull() ?: reviewState.calories
                            val p = proteinText.toDoubleOrNull() ?: reviewState.protein
                            val c = carbsText.toDoubleOrNull() ?: reviewState.carbs
                            val f = fatsText.toDoubleOrNull() ?: reviewState.fats
                            val fib = fiberText.toDoubleOrNull() ?: reviewState.fiber
                            val sug = sugarText.toDoubleOrNull() ?: reviewState.sugar

                            onSave(
                                mealName.ifBlank { "Logged Meal" },
                                cals,
                                p,
                                c,
                                f,
                                fib,
                                sug,
                                mealType,
                                notesText,
                                saveToFavorites
                            )
                        },
                        modifier = Modifier
                            .weight(1.5f)
                            .height(48.dp)
                            .testTag("confirm_save_meal_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = EmeraldPrimary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Text(
                            text = if (isEditingExisting) "Save Changes" else "Add to Daily Log",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
