package com.idol.store.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.idol.store.R
import com.idol.store.data.AdminPermissions
import com.idol.store.data.GitHubService
import com.idol.store.data.StoreApp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminScreen(onBack: () -> Unit, openEditorFor: com.idol.store.data.StoreApp? = null) {
    val vm: AdminViewModel = viewModel()

    // ویرایش درخواست‌شده از صفحه اپ — ادیتور همان پروژه باز می‌شود
    androidx.compose.runtime.LaunchedEffect(openEditorFor) {
        if (openEditorFor != null) vm.openEditor(openEditorFor)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            // هدر گرادیانی پنل مدیریت
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(HeaderGradient),
            ) {
                Box(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .size(140.dp)
                        .background(GlowGradient),
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                            tint = Color.White.copy(alpha = 0.75f),
                        )
                    }
                    Box(
                        Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(BrandGradient),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.AdminPanelSettings,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.admin_panel),
                            style = MaterialTheme.typography.titleLarge,
                            fontSize = 18.sp,
                            color = Color.White,
                        )
                        Text(
                            stringResource(R.string.admin_current_account) + " ${vm.currentLogin ?: "—"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.65f),
                        )
                    }
                }
            }

            Column(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
            ) {
            when {
                vm.loading -> Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) { CircularProgressIndicator() }

                !vm.allowed -> AdminDeniedView(vm, onBack)

                vm.editing != null -> AppForm(vm)

                else -> AdminList(vm)
            }
            }
        }
    }
}

/** حالت‌های عدم ورود: کد تایید / انتظار تایید مالک / دسترسی ندارد */
@Composable
private fun AdminDeniedView(vm: AdminViewModel, onBack: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        when {
            vm.awaitingApproval -> {
                Text(
                    stringResource(R.string.admin_awaiting_title),
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.admin_awaiting_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                vm.pushError?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                    )
                }
                if (vm.requestSent) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.admin_request_sent),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Spacer(Modifier.height(14.dp))
                if (!vm.requestSent) {
                    Button(onClick = { vm.requestApproval() }) {
                        Text(stringResource(R.string.admin_request_send))
                    }
                    Spacer(Modifier.height(8.dp))
                }
                // بررسی دستی هم امکان‌پذیر است (پولینگ خودکار هر ۱۵ ثانیه فعال است)
                OutlinedButton(onClick = { vm.reload() }) {
                    Text(stringResource(R.string.admin_check_again))
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onBack) { Text(stringResource(R.string.back)) }
            }

            else -> {
                Text(
                    stringResource(R.string.admin_no_access),
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(12.dp))
                // ورود آسان: بدون توکن دستی — device flow گیت‌هاب
                if (vm.deviceUserCode == null) {
                    Button(onClick = { vm.startEasyLogin() }, enabled = !vm.deviceBusy) {
                        Text(stringResource(R.string.admin_easy_login))
                    }
                    Spacer(Modifier.height(8.dp))
                } else {
                    Text(
                        stringResource(R.string.admin_easy_code_fmt, vm.deviceUserCode!!),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.admin_easy_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = {
                        vm.cancelEasyLogin()
                    }) { Text(stringResource(R.string.back)) }
                    return@Column
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onBack) { Text(stringResource(R.string.back)) }
            }
        }
    }
}

/** بخش‌های فقط‌سازنده: مدیریت ادمین‌ها + کدها + درخواست‌ها */
@Composable
private fun OwnerAdminsSection(vm: AdminViewModel) {
    var newLogin by remember { mutableStateOf("") }
    var newPerms by remember { mutableStateOf(setOf(AdminPermissions.MANAGE_APPS)) }

    LaunchedEffect(vm.isOwner) { if (vm.isOwner) vm.loadPendingRequests() }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surface)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            stringResource(R.string.admin_owner_section),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            stringResource(R.string.admin_owner_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // نتیجه ذخیره رجیستری — بدون این، خطاها دیده نمی‌شد
        if (vm.registrySaving) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.admin_registry_saving),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        vm.message?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        // ادمین‌های فعلی + دسترسی‌هایشان
        vm.registry?.admins?.forEach { entry ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    entry.login,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(0.8f),
                )
                AdminPermissions.ALL.forEach { perm ->
                    FilterChip(
                        selected = perm in entry.permissions,
                        onClick = {
                            val updated = if (perm in entry.permissions)
                                entry.permissions - perm else entry.permissions + perm
                            vm.addAdmin(entry.login, updated)
                        },
                        label = {
                            Text(
                                stringResource(
                                    when (perm) {
                                        AdminPermissions.MANAGE_APPS -> R.string.admin_perm_apps
                                        AdminPermissions.MANAGE_ADMINS -> R.string.admin_perm_admins
                                        else -> R.string.admin_perm_store
                                    }
                                ),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        },
                    )
                    Spacer(Modifier.width(4.dp))
                }
                IconButton(onClick = { vm.removeAdmin(entry.login) }) {
                    Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete),
                        modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                }
            }
        }

        // افزودن ادمین جدید
        OutlinedTextField(
            value = newLogin,
            onValueChange = { newLogin = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(R.string.admin_add_login)) },
            singleLine = true,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AdminPermissions.ALL.forEach { perm ->
                FilterChip(
                    selected = perm in newPerms,
                    onClick = {
                        newPerms = if (perm in newPerms) newPerms - perm else newPerms + perm
                    },
                    label = {
                        Text(
                            stringResource(
                                when (perm) {
                                    AdminPermissions.MANAGE_APPS -> R.string.admin_perm_apps
                                    AdminPermissions.MANAGE_ADMINS -> R.string.admin_perm_admins
                                    else -> R.string.admin_perm_store
                                }
                            ),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                )
            }
        }
        Button(
            onClick = {
                vm.addAdmin(newLogin.trim(), newPerms.toList())
                newLogin = ""
            },
            enabled = newLogin.isNotBlank() && !vm.registrySaving,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.admin_add_btn))
        }

        // درخواست‌های باز ورود ادمین
        HorizontalDivider()
        Text(
            stringResource(R.string.admin_pending_title),
            style = MaterialTheme.typography.titleSmall,
        )
        if (vm.pendingRequests.isEmpty()) {
            Text(
                stringResource(R.string.admin_pending_none),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val context = LocalContext.current
            vm.pendingRequests.forEach { (login, _) ->
                Column {
                    Text(login, style = MaterialTheme.typography.bodyMedium)
                    Row {
                        TextButton(onClick = {
                            vm.addAdmin(login, listOf(AdminPermissions.MANAGE_APPS))
                        }) {
                            Text(stringResource(R.string.admin_pending_approve))
                        }
                        TextButton(onClick = {
                            // باز کردن لینک تایید: issue آماده [admin-approve] می‌سازد
                            val intent = android.content.Intent(
                                android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse(vm.approvalLink(login)),
                            )
                            runCatching { context.startActivity(intent) }
                        }) {
                            Text(stringResource(R.string.admin_approval_open))
                        }
                    }
                }
            }
        }

    }
}

@Composable
private fun AdminList(vm: AdminViewModel) {
    var pendingDelete by remember { mutableStateOf<StoreApp?>(null) }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
    ) {
        if (!vm.canManageApps) {
            item {
                Text(
                    stringResource(R.string.admin_no_perms_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
        item {
            Button(
                onClick = { vm.openEditor(null) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.admin_add_new))
            }
        }
        }

        if (vm.canManageApps) {
        items(vm.apps, key = { it.id }) { app ->
            Card(
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(
                        model = app.iconUrl,
                        contentDescription = app.name,
                        size = 46.dp,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(app.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${app.id}  •  ${app.github}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    FilledTonalIconButton(onClick = { vm.openEditor(app) }) {
                        Icon(
                            Icons.Filled.Edit,
                            contentDescription = stringResource(R.string.edit),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(onClick = { pendingDelete = app }) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.delete),
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
        }

        if (vm.isOwner) {
        item {
            OwnerAdminsSection(vm)
        }
        }
        if (vm.canManageApps) {
        item {
            // کارت انتشار کاتالوگ: مدیران + دسته‌ها + دکمه انتشار
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.AdminPanelSettings,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        stringResource(R.string.admin_managers_hint),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    stringResource(R.string.admin_categories_hint),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(10.dp))
                CategoryEditor(vm)
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = { vm.publish() },
                    enabled = !vm.saving,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (vm.saving) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(stringResource(R.string.admin_publish_btn))
                }
                vm.message?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                vm.globalError?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
        }
        if (vm.isOwner) {
        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(16.dp),
            ) {
                Text(
                    stringResource(R.string.admin_store_update_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.admin_store_update_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(24.dp))
        }
        }
    }

    pendingDelete?.let { app ->
        ConfirmDeleteDialog(
            app = app,
            onConfirm = {
                vm.deleteApp(app)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

@Composable
private fun AdminTextField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
    )
}

/** مدیریت دسته‌ها با چیپ: افزودن با دکمه، حذف با ✕ */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun CategoryEditor(vm: AdminViewModel) {
    var newCat by remember { mutableStateOf("") }
    val cats = vm.categoryList()

    Column {
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (cats.isEmpty()) {
                Text(
                    stringResource(R.string.no_categories_yet),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                )
            }
            cats.forEach { cat ->
                androidx.compose.material3.InputChip(
                    selected = false,
                    onClick = {},
                    label = { Text(cat) },
                    trailingIcon = {
                        // آیکون واقعی به‌جای کاراکتر ✕ — با ناحیه‌ی لمس مناسب
                        Box(
                            Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .clickable { vm.removeCategory(cat) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(R.string.delete),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = newCat,
                onValueChange = { newCat = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text(stringResource(R.string.cat_add_hint)) },
                singleLine = true,
            )
            Spacer(Modifier.width(8.dp))
            FilledTonalButton(
                onClick = {
                    vm.addCategory(newCat)
                    newCat = ""
                },
                enabled = newCat.isNotBlank(),
            ) { Text(stringResource(R.string.cat_add_btn)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppForm(vm: AdminViewModel) {
    val editing = vm.editing!!
    var id by rememberSaveable { mutableStateOf(editing.id) }
    var name by rememberSaveable { mutableStateOf(editing.name) }
    var developer by rememberSaveable { mutableStateOf(editing.developer ?: "") }
    var category by rememberSaveable { mutableStateOf(editing.category ?: "") }
    var description by rememberSaveable { mutableStateOf(editing.description ?: "") }
    var descriptionEn by rememberSaveable { mutableStateOf(editing.descriptionEn ?: "") }
    var iconUrl by rememberSaveable { mutableStateOf(editing.iconUrl ?: "") }
    var packageName by rememberSaveable { mutableStateOf(editing.packageName ?: "") }
    var github by rememberSaveable { mutableStateOf(editing.github) }
    var website by rememberSaveable { mutableStateOf(editing.website ?: "") }
    var email by rememberSaveable { mutableStateOf(editing.email ?: "") }
    var telegram by rememberSaveable { mutableStateOf(editing.telegram ?: "") }
    var formError by remember { mutableStateOf<String?>(null) }
    var quickUrl by remember { mutableStateOf("") }
    var catMenuOpen by remember { mutableStateOf(false) }

    // اعمال نتیجه «دریافت خودکار» روی فیلدها
    androidx.compose.runtime.LaunchedEffect(vm.fetchedApp) {
        vm.fetchedApp?.let { a ->
            id = a.id
            name = a.name
            developer = a.developer ?: ""
            description = a.description ?: ""
            iconUrl = a.iconUrl ?: ""
            github = a.github
            website = a.website ?: ""
            vm.consumeFetched()
            formError = null
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        SectionHeader(
            if (vm.editingNew) stringResource(R.string.admin_new_app)
            else stringResource(R.string.admin_editing_fmt, editing.name),
        )
        Spacer(Modifier.height(4.dp))

        // ---- کارت افزودن سریع: فقط لینک ریپو → بقیه خودکار ----
        Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Column(Modifier.padding(12.dp)) {
                Text(
                    stringResource(R.string.admin_quick_title),
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    stringResource(R.string.admin_quick_hint),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = quickUrl,
                        onValueChange = { quickUrl = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("github.com/user/repo") },
                        singleLine = true,
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { vm.autoFill(quickUrl) },
                        enabled = quickUrl.isNotBlank() && !vm.fetching,
                    ) { Text(stringResource(R.string.admin_fetch)) }
                }
                if (vm.fetching) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.admin_fetching),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                vm.fetchError?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
                if (vm.fetchedLatestTag != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.admin_latest_stable_fmt, vm.fetchedLatestTag!!),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        stringResource(R.string.admin_fetch_filled),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        AdminTextField(stringResource(R.string.form_id) + " *", id) { id = it }
        AdminTextField(stringResource(R.string.form_name) + " *", name) { name = it }
        AdminTextField(stringResource(R.string.form_developer), developer) { developer = it }

        // انتخاب دسته از منوی دسته‌های موجود (یا بدون دسته)
        ExposedDropdownMenuBox(
            expanded = catMenuOpen,
            onExpandedChange = { catMenuOpen = it },
        ) {
            OutlinedTextField(
                value = category,
                onValueChange = { category = it },
                label = { Text(stringResource(R.string.form_category_select)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .menuAnchor(),
                singleLine = true,
            )
            ExposedDropdownMenu(
                expanded = catMenuOpen,
                onDismissRequest = { catMenuOpen = false },
            ) {
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(stringResource(R.string.form_no_category)) },
                    onClick = {
                        category = ""
                        catMenuOpen = false
                    },
                )
                vm.categoryList().forEach { cat ->
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(cat) },
                        onClick = {
                            category = cat
                            catMenuOpen = false
                        },
                    )
                }
            }
        }
        OutlinedTextField(
            value = description,
            onValueChange = { description = it },
            label = { Text(stringResource(R.string.form_description)) },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = descriptionEn,
            onValueChange = { descriptionEn = it },
            label = { Text(stringResource(R.string.form_description_en)) },
            modifier = Modifier.fillMaxWidth(),
        )
        AdminTextField(stringResource(R.string.form_icon_url), iconUrl) { iconUrl = it }
        AdminTextField(stringResource(R.string.form_package) + " *", packageName) { packageName = it.trim() }
        Text(
            stringResource(R.string.form_package_hint),
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AdminTextField(stringResource(R.string.form_github) + " *", github) { github = it }
        AdminTextField(stringResource(R.string.form_website), website) { website = it }
        AdminTextField(stringResource(R.string.form_email), email) { email = it }
        AdminTextField(stringResource(R.string.form_telegram), telegram) { telegram = it }

        formError?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
        }

        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            val context = androidx.compose.ui.platform.LocalContext.current
            Button(
                modifier = Modifier.weight(1f),
                onClick = {
                    when {
                        id.isBlank() -> formError = context.getString(R.string.form_err_id)
                        name.isBlank() -> formError = context.getString(R.string.form_err_name)
                        !packageName.trim().matches(Regex("^[A-Za-z][A-Za-z0-9_]*(\\\\.[A-Za-z][A-Za-z0-9_]*)+$")) ->
                            formError = context.getString(R.string.form_err_package)
                        GitHubService.repoFromUrl(github) == null ->
                            formError = context.getString(R.string.form_err_github)
                        else -> {
                            formError = null
                            vm.upsertApp(
                                StoreApp(
                                    id = id.trim(),
                                    name = name.trim(),
                                    developer = developer.trim().ifBlank { null },
                                    category = category.trim().ifBlank { null },
                                    description = description.trim().ifBlank { null },
                                    descriptionEn = descriptionEn.trim().ifBlank { null },
                                    iconUrl = iconUrl.trim().ifBlank { null },
                                    packageName = packageName.trim(),
                                    github = GitHubService.repoFromUrl(github.trim())!!,
                                    website = website.trim().ifBlank { null },
                                    email = email.trim().ifBlank { null },
                                    telegram = telegram.trim().ifBlank { null },
                                )
                            )
                        }
                    }
                },
            ) { Text(stringResource(R.string.form_save_list)) }
            OutlinedButton(onClick = { vm.closeEditor() }, modifier = Modifier.weight(0.5f)) {
                Text(stringResource(R.string.form_cancel))
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            stringResource(R.string.admin_local_note),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun ConfirmDeleteDialog(
    app: StoreApp,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_dialog_title_fmt, app.name)) },
        text = { Text(stringResource(R.string.delete_dialog_text)) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.delete_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.form_cancel)) }
        },
    )
}
