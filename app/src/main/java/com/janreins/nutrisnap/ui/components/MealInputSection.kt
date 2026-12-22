package com.janreins.nutrisnap.ui.components

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.janreins.nutrisnap.data.ai.PhotoScanMode
import com.janreins.nutrisnap.data.model.FavoriteMeal
import com.janreins.nutrisnap.data.model.MealRecord
import com.janreins.nutrisnap.ui.theme.EmeraldContainer
import com.janreins.nutrisnap.ui.theme.EmeraldDark
import com.janreins.nutrisnap.ui.theme.EmeraldPrimary
import com.janreins.nutrisnap.ui.theme.MacroCaloriesColor
import com.janreins.nutrisnap.ui.theme.MacroFatsColor
import java.io.File
import kotlin.math.roundToInt

@Composable
fun MealInputSection(
    isAnalyzing: Boolean,
    analysisStatusText: String,
    favorites: List<FavoriteMeal>,
    recentMeals: List<MealRecord>,
    onAnalyzeText: (String) -> Unit,
    onAnalyzePhoto: (Bitmap, String?, PhotoScanMode) -> Unit,
    onQuickReLog: (
        mealName: String,
        calories: Int,
        protein: Double,
        carbs: Double,
        fats: Double,
        fiber: Double,
        sugar: Double,
        mealType: String,
        notes: String
    ) -> Unit,
    onToggleFavoriteMeal: (MealRecord) -> Unit,
    onRemoveFavorite: (FavoriteMeal) -> Unit,
    onLogManually: (
        name: String,
        calories: Int,
        protein: Double,
        carbs: Double,
        fats: Double,
        fiber: Double,
        sugar: Double,
        mealType: String,
        notes: String
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current

    var selectedTabIndex by remember { mutableIntStateOf(0) }
    var textInput by remember { mutableStateOf("") }
    var selectedPhotoBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var photoNoteInput by remember { mutableStateOf("") }
    var photoScanMode by remember { mutableStateOf(PhotoScanMode.FOOD_PLATE) }

    // Manual Log state
    var manualName by remember { mutableStateOf("") }
    var manualMealType by remember { mutableStateOf("Meal") }
    var manualCalories by remember { mutableStateOf("") }
    var manualProtein by remember { mutableStateOf("") }
    var manualCarbs by remember { mutableStateOf("") }
    var manualFats by remember { mutableStateOf("") }

    var tempCameraUri by remember { mutableStateOf<Uri?>(null) }

    // Zero-permission Android Photo Picker (Google Play Policy compliant)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        uri?.let {
            val bitmap = uriToBitmap(context, it)
            if (bitmap != null) {
                selectedPhotoBitmap = bitmap
            } else {
                Toast.makeText(context, "Could not load selected photo", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // High-resolution Camera Launcher with FileProvider
    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success: Boolean ->
        if (success && tempCameraUri != null) {
            val bitmap = uriToBitmap(context, tempCameraUri!!)
            if (bitmap != null) {
                selectedPhotoBitmap = bitmap
            }
        }
    }

    // Camera Permission Launcher
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        if (isGranted) {
            val photoFile = createTempImageFile(context)
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                photoFile
            )
            tempCameraUri = uri
            takePictureLauncher.launch(uri)
        } else {
            Toast.makeText(context, "Camera permission is required to snap food photos", Toast.LENGTH_SHORT).show()
        }
    }

    val quickSuggestions = listOf(
        "Chicken adobo with 1 cup rice",
        "2 fried eggs, 2 slices toast & butter",
        "Grilled salmon with roasted vegetables",
        "1 cup oatmeal with banana and honey",
        "Protein shake with almond milk",
        "Tapsilog with sunny side up egg"
    )

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("meal_input_card"),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(EmeraldContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = EmeraldPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = "Log Your Meal",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // 4 Input Mode Tabs (Describe / Scan / Quick / Manual)
            TabRow(
                selectedTabIndex = selectedTabIndex,
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                contentColor = EmeraldPrimary,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp)),
                indicator = { tabPositions ->
                    if (selectedTabIndex < tabPositions.size) {
                        TabRowDefaults.SecondaryIndicator(
                            modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTabIndex]),
                            color = EmeraldPrimary,
                            height = 3.dp
                        )
                    }
                },
                divider = {}
            ) {
                Tab(
                    selected = selectedTabIndex == 0,
                    onClick = { selectedTabIndex = 0 },
                    text = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(imageVector = Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text("Describe", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
                        }
                    },
                    modifier = Modifier.testTag("tab_describe")
                )
                Tab(
                    selected = selectedTabIndex == 1,
                    onClick = { selectedTabIndex = 1 },
                    text = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(imageVector = Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text("Scan", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
                        }
                    },
                    modifier = Modifier.testTag("tab_photo")
                )
                Tab(
                    selected = selectedTabIndex == 2,
                    onClick = { selectedTabIndex = 2 },
                    text = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(imageVector = Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text("Quick", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
                        }
                    },
                    modifier = Modifier.testTag("tab_quick")
                )
                Tab(
                    selected = selectedTabIndex == 3,
                    onClick = { selectedTabIndex = 3 },
                    text = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(imageVector = Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text("Manual", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
                        }
                    },
                    modifier = Modifier.testTag("tab_manual")
                )
            }

            // Tab 0: Describe via Natural Text
            if (selectedTabIndex == 0) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = textInput,
                        onValueChange = { textInput = it },
                        placeholder = { Text("e.g. 200g chicken adobo with 1 cup jasmine rice and steamed broccoli") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("meal_text_input"),
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = EmeraldPrimary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f),
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                        ),
                        minLines = 2,
                        maxLines = 4,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            if (textInput.isNotBlank() && !isAnalyzing) {
                                focusManager.clearFocus()
                                onAnalyzeText(textInput)
                            }
                        })
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        quickSuggestions.forEach { suggestion ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                    .clickable { textInput = suggestion }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = suggestion,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Button(
                        onClick = {
                            focusManager.clearFocus()
                            onAnalyzeText(textInput)
                        },
                        enabled = textInput.isNotBlank() && !isAnalyzing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("estimate_macros_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = EmeraldPrimary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        if (isAnalyzing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(analysisStatusText, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Analyze Meal with Gemini AI",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Tab 1: Food Plate & Nutrition Label Scanner
            if (selectedTabIndex == 1) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // Mode selector chips
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = photoScanMode == PhotoScanMode.FOOD_PLATE,
                            onClick = { photoScanMode = PhotoScanMode.FOOD_PLATE },
                            label = { Text("Food Plate", fontWeight = FontWeight.SemiBold) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Restaurant,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = EmeraldContainer,
                                selectedLabelColor = EmeraldDark,
                                selectedLeadingIconColor = EmeraldDark
                            ),
                            modifier = Modifier.testTag("scan_mode_food_plate")
                        )
                        FilterChip(
                            selected = photoScanMode == PhotoScanMode.NUTRITION_LABEL,
                            onClick = { photoScanMode = PhotoScanMode.NUTRITION_LABEL },
                            label = { Text("Nutrition Label", fontWeight = FontWeight.SemiBold) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.DocumentScanner,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = EmeraldContainer,
                                selectedLabelColor = EmeraldDark,
                                selectedLeadingIconColor = EmeraldDark
                            ),
                            modifier = Modifier.testTag("scan_mode_nutrition_label")
                        )
                    }

                    if (selectedPhotoBitmap == null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    val permissionCheck = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.CAMERA
                                    )
                                    if (permissionCheck == PackageManager.PERMISSION_GRANTED) {
                                        val photoFile = createTempImageFile(context)
                                        val uri = FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.fileprovider",
                                            photoFile
                                        )
                                        tempCameraUri = uri
                                        takePictureLauncher.launch(uri)
                                    } else {
                                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(64.dp)
                                    .testTag("camera_snap_button"),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = EmeraldContainer,
                                    contentColor = EmeraldDark
                                )
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(imageVector = Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(22.dp))
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = if (photoScanMode == PhotoScanMode.NUTRITION_LABEL) "Snap Label" else "Snap Camera",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                }
                            }

                            Button(
                                onClick = {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(64.dp)
                                    .testTag("gallery_pick_button"),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(imageVector = Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(22.dp))
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text("Pick Photo", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .clip(RoundedCornerShape(16.dp))
                        ) {
                            Image(
                                bitmap = selectedPhotoBitmap!!.asImageBitmap(),
                                contentDescription = "Selected meal photo",
                                modifier = Modifier.fillMaxWidth(),
                                contentScale = ContentScale.Crop
                            )
                            IconButton(
                                onClick = { selectedPhotoBitmap = null },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(8.dp)
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.6f))
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Remove photo",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        OutlinedTextField(
                            value = photoNoteInput,
                            onValueChange = { photoNoteInput = it },
                            placeholder = {
                                Text(
                                    if (photoScanMode == PhotoScanMode.NUTRITION_LABEL) {
                                        "Optional product name or brand hint"
                                    } else {
                                        "Optional note (e.g. cooked with olive oil, half portion)"
                                    }
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            singleLine = true
                        )

                        Button(
                            onClick = {
                                selectedPhotoBitmap?.let { bmp ->
                                    onAnalyzePhoto(bmp, photoNoteInput, photoScanMode)
                                }
                            },
                            enabled = !isAnalyzing,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("analyze_photo_button"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = EmeraldPrimary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            if (isAnalyzing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(analysisStatusText, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            } else {
                                Icon(
                                    imageVector = if (photoScanMode == PhotoScanMode.NUTRITION_LABEL) Icons.Rounded.DocumentScanner else Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (photoScanMode == PhotoScanMode.NUTRITION_LABEL) "Read Nutrition Label" else "Analyze Photo with Gemini",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // Tab 2: Quick Re-Log (Favorites & Recent Meals)
            if (selectedTabIndex == 2) {
                QuickReLogSection(
                    favorites = favorites,
                    recentMeals = recentMeals,
                    onQuickReLog = onQuickReLog,
                    onToggleFavoriteMeal = onToggleFavoriteMeal,
                    onRemoveFavorite = onRemoveFavorite
                )
            }

            // Tab 3: Manual Log Entry
            if (selectedTabIndex == 3) {
                val mealTypes = listOf("Breakfast", "Lunch", "Dinner", "Snack")
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = manualName,
                        onValueChange = { manualName = it },
                        label = { Text("Meal Name") },
                        placeholder = { Text("e.g. Greek Yogurt with Walnuts") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_meal_name_input"),
                        shape = RoundedCornerShape(12.dp)
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        mealTypes.forEach { type ->
                            FilterChip(
                                selected = manualMealType.equals(type, ignoreCase = true),
                                onClick = { manualMealType = type },
                                label = { Text(type) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = EmeraldContainer,
                                    selectedLabelColor = EmeraldDark
                                )
                            )
                        }
                    }

                    OutlinedTextField(
                        value = manualCalories,
                        onValueChange = { manualCalories = it.filter { c -> c.isDigit() } },
                        label = { Text("Calories (kcal)") },
                        leadingIcon = {
                            Icon(imageVector = Icons.Rounded.LocalFireDepartment, contentDescription = null, tint = MacroCaloriesColor)
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_calories_input"),
                        shape = RoundedCornerShape(12.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = manualProtein,
                            onValueChange = { manualProtein = it.filter { c -> c.isDigit() || c == '.' } },
                            label = { Text("Protein (g)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("manual_protein_input"),
                            shape = RoundedCornerShape(12.dp)
                        )
                        OutlinedTextField(
                            value = manualCarbs,
                            onValueChange = { manualCarbs = it.filter { c -> c.isDigit() || c == '.' } },
                            label = { Text("Carbs (g)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("manual_carbs_input"),
                            shape = RoundedCornerShape(12.dp)
                        )
                        OutlinedTextField(
                            value = manualFats,
                            onValueChange = { manualFats = it.filter { c -> c.isDigit() || c == '.' } },
                            label = { Text("Fats (g)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("manual_fats_input"),
                            shape = RoundedCornerShape(12.dp)
                        )
                    }

                    Button(
                        onClick = {
                            val cals = manualCalories.toIntOrNull() ?: 0
                            val p = manualProtein.toDoubleOrNull() ?: 0.0
                            val c = manualCarbs.toDoubleOrNull() ?: 0.0
                            val f = manualFats.toDoubleOrNull() ?: 0.0

                            onLogManually(
                                manualName.ifBlank { "Logged Meal" },
                                cals,
                                p,
                                c,
                                f,
                                0.0,
                                0.0,
                                manualMealType,
                                "Manually logged"
                            )

                            manualName = ""
                            manualCalories = ""
                            manualProtein = ""
                            manualCarbs = ""
                            manualFats = ""
                        },
                        enabled = manualName.isNotBlank() || manualCalories.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("save_manual_meal_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = EmeraldPrimary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(imageVector = Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Log Meal Directly", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickReLogSection(
    favorites: List<FavoriteMeal>,
    recentMeals: List<MealRecord>,
    onQuickReLog: (
        mealName: String,
        calories: Int,
        protein: Double,
        carbs: Double,
        fats: Double,
        fiber: Double,
        sugar: Double,
        mealType: String,
        notes: String
    ) -> Unit,
    onToggleFavoriteMeal: (MealRecord) -> Unit,
    onRemoveFavorite: (FavoriteMeal) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("quick_relog_section"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (favorites.isEmpty() && recentMeals.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                    .padding(18.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Star favorite meals or log a few meals first to re-log them here in one tap.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            return
        }

        if (favorites.isNotEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = null,
                    tint = MacroFatsColor,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Favorites (${favorites.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                favorites.take(6).forEach { fav ->
                    QuickMealRow(
                        title = fav.mealName,
                        subtitle = "${fav.calories} kcal • ${fav.proteinGrams.roundToInt()}P / ${fav.carbsGrams.roundToInt()}C / ${fav.fatsGrams.roundToInt()}F",
                        onAddClick = {
                            onQuickReLog(
                                fav.mealName,
                                fav.calories,
                                fav.proteinGrams,
                                fav.carbsGrams,
                                fav.fatsGrams,
                                fav.fiberGrams,
                                fav.sugarGrams,
                                fav.mealType,
                                fav.notes
                            )
                        },
                        secondaryIcon = Icons.Rounded.DeleteOutline,
                        secondaryDesc = "Remove favorite",
                        secondaryTint = MaterialTheme.colorScheme.onSurfaceVariant,
                        onSecondaryClick = { onRemoveFavorite(fav) },
                        rowTag = "quick_favorite_${fav.id}"
                    )
                }
            }
        }

        if (recentMeals.isNotEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.History,
                    contentDescription = null,
                    tint = EmeraldPrimary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Recent Meals",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                recentMeals.take(5).forEach { meal ->
                    val isFav = favorites.any {
                        it.mealName.equals(meal.mealName, ignoreCase = true) && it.calories == meal.calories
                    }
                    QuickMealRow(
                        title = meal.mealName,
                        subtitle = "${meal.calories} kcal • ${meal.proteinGrams.roundToInt()}P / ${meal.carbsGrams.roundToInt()}C / ${meal.fatsGrams.roundToInt()}F",
                        onAddClick = {
                            onQuickReLog(
                                meal.mealName,
                                meal.calories,
                                meal.proteinGrams,
                                meal.carbsGrams,
                                meal.fatsGrams,
                                meal.fiberGrams,
                                meal.sugarGrams,
                                meal.mealType,
                                meal.notes
                            )
                        },
                        secondaryIcon = if (isFav) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        secondaryDesc = if (isFav) "Remove from favorites" else "Save to favorites",
                        secondaryTint = if (isFav) MacroFatsColor else MaterialTheme.colorScheme.onSurfaceVariant,
                        onSecondaryClick = { onToggleFavoriteMeal(meal) },
                        rowTag = "quick_recent_${meal.id}"
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickMealRow(
    title: String,
    subtitle: String,
    onAddClick: () -> Unit,
    secondaryIcon: androidx.compose.ui.graphics.vector.ImageVector,
    secondaryDesc: String,
    secondaryTint: Color,
    onSecondaryClick: () -> Unit,
    rowTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag(rowTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onSecondaryClick,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = secondaryIcon,
                    contentDescription = secondaryDesc,
                    tint = secondaryTint,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(
                onClick = onAddClick,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(EmeraldContainer)
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Quick log $title",
                    tint = EmeraldDark,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

private fun createTempImageFile(context: Context): File {
    val storageDir = File(context.cacheDir, "camera")
    if (!storageDir.exists()) {
        storageDir.mkdirs()
    }
    return File.createTempFile("SNAP_", ".jpg", storageDir)
}

private fun uriToBitmap(context: Context, uri: Uri): Bitmap? {
    return try {
        val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOptions)
        }

        val maxDim = 1280
        var sampleSize = 1
        while (boundsOptions.outWidth / sampleSize > maxDim * 2 ||
            boundsOptions.outHeight / sampleSize > maxDim * 2
        ) {
            sampleSize *= 2
        }

        val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOptions)
        } ?: return null

        val rotationDegrees = try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = android.media.ExifInterface(stream)
                when (exif.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL)) {
                    android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        } catch (_: Exception) {
            0f
        }

        if (rotationDegrees != 0f) {
            val matrix = android.graphics.Matrix().apply { postRotate(rotationDegrees) }
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        } else {
            decoded
        }
    } catch (_: Exception) {
        null
    }
}
