# Test-PifuJar.ps1 -- offline structural verification of the pifu mod jar.
#
# Pure ASCII on purpose: PowerShell 5.1 decodes BOM-less UTF-8 files as ANSI, and
# non-ASCII characters in this script would swallow the following statement.
#
# Design note: content counts are checked as "jar == source tree" (so adding a hat or a
# skin never breaks the build) plus a floor equal to the ported baseline (so losing the
# 349 hats or the weapon skins always breaks it).
#
# Run:  powershell -NoProfile -ExecutionPolicy Bypass -File tools\Test-PifuJar.ps1
#       (or: .\gradlew.bat build  ->  check  ->  verifyPifu)
#
# Exit code 0 = every check passed.

param(
    [string]$Jar = ''
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem

$projectRoot = Split-Path -Parent $PSScriptRoot
$resRoot = Join-Path $projectRoot 'src\main\resources'

if ([string]::IsNullOrWhiteSpace($Jar)) {
    $libsDir = Join-Path $projectRoot 'build\libs'
    $candidate = Get-ChildItem $libsDir -Filter 'pifu-*.jar' -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notlike '*-sources.jar' } |
        Sort-Object LastWriteTime -Descending |
        Select-Object -First 1
    if ($null -eq $candidate) {
        Write-Host "FAIL | no pifu-*.jar under $libsDir -- build first" -ForegroundColor Red
        exit 1
    }
    $Jar = $candidate.FullName
}

if (-not (Test-Path $Jar)) {
    Write-Host "FAIL | jar not found: $Jar" -ForegroundColor Red
    exit 1
}

$script:pass = 0
$script:fail = 0
$script:failedNames = New-Object System.Collections.ArrayList

function Check {
    param([string]$Name, [bool]$Ok, [string]$Detail = '')
    if ($Ok) {
        $script:pass++
        Write-Host ("PASS | " + $Name)
    } else {
        $script:fail++
        [void]$script:failedNames.Add($Name)
        if ([string]::IsNullOrEmpty($Detail)) {
            Write-Host ("FAIL | " + $Name) -ForegroundColor Red
        } else {
            Write-Host ("FAIL | " + $Name + "  -- " + $Detail) -ForegroundColor Red
        }
    }
}

# Count files in the source tree (recursive), optionally by suffix.
# Private content (the DeltaForce set, license All Rights Reserved) lives OUTSIDE src/main/resources,
# in ../private-assets, and only goes into a "-PprivateContent=true" build. The roots list is filled in
# after the jar is opened: the private root is added only when this jar actually carries the set, so the
# "jar == source tree" invariant holds for both build flavours.
$script:resRoots = @($resRoot)

function Count-Source {
    param([string]$RelDir, [string]$Suffix = '')
    $total = 0
    $found = $false
    foreach ($root in $script:resRoots) {
        $dir = Join-Path $root $RelDir
        if (-not (Test-Path $dir)) { continue }
        $found = $true
        $items = Get-ChildItem $dir -Recurse -File
        if ([string]::IsNullOrEmpty($Suffix)) {
            $total += $items.Count
        } else {
            $total += ($items | Where-Object { $_.Name.EndsWith($Suffix) } | Measure-Object).Count
        }
    }
    if (-not $found) { return -1 }
    return $total
}

Write-Host ("=== pifu jar self-check ===")
Write-Host ("jar: " + $Jar)
Write-Host ("size: " + (Get-Item $Jar).Length + " bytes")
Write-Host ""

# Ported baseline -- the numbers this mod shipped with when it was adapted to API v3.
$BASE_HATS = 349
$BASE_WEAPON_SKINS = 75
$BASE_HAT_MODELS = 352
$BASE_HAT_TEXTURES = 417
$BASE_HAT_MCMETA = 131
$BASE_WEAPON_MODELS = 108

$zip = [System.IO.Compression.ZipFile]::OpenRead($Jar)
try {
    $entries = @{}
    foreach ($e in $zip.Entries) { $entries[$e.FullName] = $e }
    $script:entriesRef = $entries

    function Entry-Exists {
        param([string]$Path)
        return $script:entriesRef.ContainsKey($Path)
    }

    function Read-EntryText {
        param([string]$Path)
        $e = $script:entriesRef[$Path]
        if ($null -eq $e) { return $null }
        $stream = $e.Open()
        try {
            $reader = New-Object System.IO.StreamReader($stream, [System.Text.Encoding]::UTF8)
            return $reader.ReadToEnd()
        } finally {
            $stream.Dispose()
        }
    }

    function Read-EntryLatin1 {
        param([string]$Path)
        $e = $script:entriesRef[$Path]
        if ($null -eq $e) { return $null }
        $stream = $e.Open()
        try {
            $ms = New-Object System.IO.MemoryStream
            $stream.CopyTo($ms)
            return [System.Text.Encoding]::GetEncoding(28591).GetString($ms.ToArray())
        } finally {
            $stream.Dispose()
        }
    }

    function Count-Entries {
        param([string]$Prefix, [string]$Suffix)
        $n = 0
        foreach ($name in $script:entriesRef.Keys) {
            if ($name.StartsWith($Prefix) -and $name.EndsWith($Suffix)) { $n++ }
        }
        return $n
    }

    function Get-EntryNames {
        param([string]$Prefix, [string]$Suffix)
        $out = New-Object System.Collections.ArrayList
        foreach ($name in $script:entriesRef.Keys) {
            if ($name.StartsWith($Prefix) -and $name.EndsWith($Suffix)) { [void]$out.Add($name) }
        }
        return $out
    }

    # Private set present? Then its source files live in ../private-assets and must count too.
    if (Entry-Exists 'assets/pifu/bedrock/skins_df.json') {
        $privateRoot = Join-Path $projectRoot '..\private-assets'
        if (Test-Path $privateRoot) {
            $script:resRoots = @($resRoot, (Resolve-Path $privateRoot).Path)
            Write-Host "  [info] private content detected (DeltaForce set): also counting ../private-assets"
        }
    }

    # ------------------------------------------------- 1. mod metadata
    $modJsonText = Read-EntryText 'fabric.mod.json'
    Check 'jar contains fabric.mod.json' ($null -ne $modJsonText)
    $mod = $modJsonText | ConvertFrom-Json

    Check 'mod id is pifu' ($mod.id -eq 'pifu') ("id=" + $mod.id)
    Check 'mod name mentions pifu' ($mod.name -like '*pifu*') ("name=" + $mod.name)

    $epMain = @($mod.entrypoints.main)
    $epClient = @($mod.entrypoints.client)
    $epSkins = @($mod.entrypoints.habitrain_lottery_skins)
    Check 'entrypoint main = com.pifu.Hats' ($epMain -contains 'com.pifu.Hats') ($epMain -join ',')
    Check 'entrypoint client = com.pifu.client.ClientSetup' ($epClient -contains 'com.pifu.client.ClientSetup') ($epClient -join ',')
    Check 'entrypoint habitrain_lottery_skins = com.pifu.compat.PifuSkinRegistrar' ($epSkins -contains 'com.pifu.compat.PifuSkinRegistrar') ($epSkins -join ',')

    Check 'depends on habitrain_lottery >= 1.3.0' ($mod.depends.habitrain_lottery -eq '>=1.3.0') ("depends=" + $mod.depends.habitrain_lottery)
    Check 'production mixin list is empty' (@($mod.mixins).Count -eq 0)
    Check 'depends on habitrain_lottery_skin_api alias' ($mod.depends.habitrain_lottery_skin_api -eq '*') ("alias=" + $mod.depends.habitrain_lottery_skin_api)
    Check 'depends on minecraft 1.21.1' ($mod.depends.minecraft -eq '1.21.1') ("minecraft=" + $mod.depends.minecraft)
    Check 'skin_api custom version is 3' ([int]$mod.custom.'habitrain_lottery:skin_api'.version -eq 3) ("version=" + $mod.custom.'habitrain_lottery:skin_api'.version)
    Check 'skin_effects custom version is 1' ([int]$mod.custom.'habitrain_lottery:skin_effects'.version -eq 1) ("version=" + $mod.custom.'habitrain_lottery:skin_effects'.version)

    # ------------------------------------------------- 2. mixin configs
    Check 'no retired mixin configs' (-not (Entry-Exists 'pifu.mixins.json') -and
            -not (Entry-Exists 'pifu.habitskins.mixins.json') -and -not (Entry-Exists 'pifu.sre.mixins.json'))
    Check 'no production mixin classes' (@(Get-EntryNames 'com/pifu/mixin/' '.class').Count -eq 0)
    Check 'no sibling mod plugin' (-not (Entry-Exists 'com/pifu/compat/HabitrainSkinsMixinPlugin.class'))
    $bindings = Read-EntryLatin1 'com/pifu/client/PifuRenderBindings.class'
    Check 'client installs the render pipeline' ((Read-EntryLatin1 'com/pifu/client/ClientSetup.class').Contains('PifuRenderBindings'))
    foreach ($hook in @('CustomSkinRenderPipeline','HIDE_BACK','HIDE_VIRTUAL_HAT','HIDE_HEAD_ITEM','HAND','ITEM','HOLDER',
            'MODEL','HIDE_ARM','HELD_ITEM','AFTER_SETUP','HudVisibilityGate','registerWardrobeActionWidget',
            'LivingEntityFeatureRendererRegistrationCallback','McsKnifeRenderer','HatRenderLayer','PifuMeshModels')) {
        Check ('production render binding ' + $hook) ($bindings.Contains($hook))
    }
    Check 'access widener is declared and remapped for production' (
        $mod.accessWidener -eq 'pifu.accesswidener' -and
        (Read-EntryText 'pifu.accesswidener') -match '^accessWidener\s+v2\s+intermediary')

    $deadHostRefs = @(
        'com/habitrain/lottery/config/LotteryConfigService',
        'com/habitrain/lottery/config/PoolConfigModels',
        'com/habitrain/lottery/config/SkinsQualityConfig',
        'com/habitrain/lottery/bridge/LotteryManagerBridge',
        'com/habitrain/lottery/client/PoolCoverLookup'
    )
    $classNames = Get-EntryNames 'com/pifu/' '.class'
    $hitRefs = @()
    foreach ($cn in $classNames) {
        $text = Read-EntryLatin1 $cn
        foreach ($ref in $deadHostRefs) {
            if ($text.Contains($ref)) { $hitRefs += ($cn + ' -> ' + $ref) }
        }
    }
    Check 'no bytecode reference to retired host API classes' ($hitRefs.Count -eq 0) (($hitRefs | Select-Object -First 3) -join ' ; ')

    $deadLocalClasses = @(
        'com/pifu/compat/LotteryAutoConfig.class',
        'com/pifu/compat/LotteryEntries.class',
        'com/pifu/compat/HatLootIcons.class',
        'com/pifu/compat/HabiSkinRegistrar.class',
        'com/pifu/mixin/sre/LotteryPoolHatMixin.class',
        'com/pifu/mixin/sre/PoolCoverLookupHatCoverMixin.class',
        'com/pifu/mixin/sre/LootScreenUtilsHatIconMixin.class',
        'com/pifu/mixin/sre/TextureWidgetHatIconMixin.class'
    )
    $deadLocalFound = @()
    foreach ($c in $deadLocalClasses) { if (Entry-Exists $c) { $deadLocalFound += $c } }
    Check 'retired local classes are gone' ($deadLocalFound.Count -eq 0) ($deadLocalFound -join ',')

    Check 'PifuSkinRegistrar class is shipped' (Entry-Exists 'com/pifu/compat/PifuSkinRegistrar.class')
    $regText = Read-EntryLatin1 'com/pifu/compat/PifuSkinRegistrar.class'
    Check 'registrar uses SkinQuality (API v3 quality field)' ($regText.Contains('com/habitrain/lottery/api/skin/SkinQuality'))
    Check 'registrar binds hat items (SkinItems)' ($regText.Contains('com/habitrain/lottery/api/skin/SkinItems'))
    Check 'registrar restricts skins to their own item (SkinEffects)' ($regText.Contains('com/habitrain/lottery/api/skin/SkinEffects'))
    Check 'registrar keeps the hats item namespace' ($regText.Contains('hats'))
    # 2026-10-07 architecture convergence: the own-state equip bridge (HabiEquipBridge) is retired --
    # equipment now goes through the main mod's own HabiSkinPlayerApi/InventorySkinApplier path.
    Check 'retired own-state equip bridge is gone' (-not (Entry-Exists 'com/pifu/compat/HabiEquipBridge.class'))

    # ------------------------------------------------- 4. hat content: jar == source, and >= baseline
    $hatModelTotal = Count-Entries 'assets/hats/models/item/' '.json'
    $hatInHand = Count-Entries 'assets/hats/models/item/' '_in_hand.json'
    # 2026-10-07: assets/hats/models/item/skins/back/<id>.json are the official `back` (body cosmetic)
    # models shipped for the main mod's 1.1.51 back type -- they are NOT hats (no _in_hand variant, no
    # display.head, no item.hats.<id> name). They are counted and asserted separately in section 4b.
    $backModelTotal = Count-Entries 'assets/hats/models/item/skins/back/' '.json'
    $hatBase = $hatModelTotal - $hatInHand - $backModelTotal

    Check 'hat model json: jar matches source' ($hatModelTotal -eq (Count-Source 'assets\hats\models\item' '.json')) ("jar=" + $hatModelTotal + " src=" + (Count-Source 'assets\hats\models\item' '.json'))
    Check 'hat model json: not below the ported baseline' ($hatModelTotal -ge $BASE_HAT_MODELS) ("jar=" + $hatModelTotal + " baseline=" + $BASE_HAT_MODELS)

    $blacklist = @('hatparent', 'hatparent2', 'haticon', 'simplehats_icon', 'skin_stub')
    $hatIds = New-Object System.Collections.ArrayList
    $hatFrameIds = New-Object System.Collections.ArrayList
    foreach ($name in (Get-EntryNames 'assets/hats/models/item/' '.json')) {
        $id = $name.Substring('assets/hats/models/item/'.Length)
        $id = $id.Substring(0, $id.Length - '.json'.Length)
        if ($id.EndsWith('_in_hand')) { continue }
        # Sub-directory ids are not hats: skins/back/<id> are the official back cosmetics, asserted in 4b.
        if ($id.Contains('/')) { continue }
        # <id>__f1 / __f2 ... are animation frames of <id>, not hats of their own (see HatFrames):
        # they share the base model's texture and must not get their own name, in-hand model or rarity.
        if ($id -match '__f[0-9]+$') { [void]$hatFrameIds.Add($id); continue }
        if ($blacklist -contains $id) { continue }
        [void]$hatIds.Add($id)
    }
    if ($hatFrameIds.Count -gt 0) {
        Write-Output ("  [info] animation frames shipped (not counted as hats): " + ($hatFrameIds -join ','))
    }
    Check 'registrable hat count: not below the ported baseline (349)' ($hatIds.Count -ge $BASE_HATS) ("count=" + $hatIds.Count)
    Check 'registrable hats: unused _in_hand variants are removed' ($hatInHand -eq 0) ("hats=" + $hatIds.Count + " in_hand=" + $hatInHand)
    Check 'base models = registrable hats + utility models + animation frames' ($hatBase -eq ($hatIds.Count + 4 + $hatFrameIds.Count)) ("base=" + $hatBase + " hats=" + $hatIds.Count + " frames=" + $hatFrameIds.Count)
    $hatSkinModels = Count-Entries 'assets/hats/skin_models/' '.json'
    Check 'migrated hat skin_models count matches registrable hats' ($hatSkinModels -eq $hatIds.Count) ("skin_models=" + $hatSkinModels + " hats=" + $hatIds.Count)

    $hatPng = Count-Entries 'assets/hats/textures/' '.png'
    $hatMcmeta = Count-Entries 'assets/hats/textures/' '.mcmeta'
    Check 'hat texture png: jar matches source' ($hatPng -eq (Count-Source 'assets\hats\textures' '.png')) ("jar=" + $hatPng)
    Check 'hat texture png: not below the ported baseline' ($hatPng -ge $BASE_HAT_TEXTURES) ("jar=" + $hatPng + " baseline=" + $BASE_HAT_TEXTURES)
    Check 'animated texture mcmeta: jar matches source' ($hatMcmeta -eq (Count-Source 'assets\hats\textures' '.mcmeta')) ("jar=" + $hatMcmeta)
    Check 'animated texture mcmeta: not below the ported baseline' ($hatMcmeta -ge $BASE_HAT_MCMETA) ("jar=" + $hatMcmeta + " baseline=" + $BASE_HAT_MCMETA)
    # A multi-frame strip (taller than wide) IS a texture animation: without the same-named .mcmeta the
    # client loads it as ONE static sprite and every frame smears across the model. Found by the owner on
    # 2026-10-08 with the first batch of animated weapon skins, so it is now a build gate.
    $stripNoMeta = @()
    foreach ($entry in $zip.Entries) {
        if (-not $entry.FullName.EndsWith('.png')) { continue }
        if ($entry.FullName -notlike 'assets/*/textures/*') { continue }
        $stream = $entry.Open()
        try {
            $head = New-Object byte[] 24
            $read = $stream.Read($head, 0, 24)
        } finally { $stream.Close() }
        if ($read -lt 24) { continue }
        $w = [int]$head[16] * 16777216 + [int]$head[17] * 65536 + [int]$head[18] * 256 + [int]$head[19]
        $h = [int]$head[20] * 16777216 + [int]$head[21] * 65536 + [int]$head[22] * 256 + [int]$head[23]
        if ($h -le $w) { continue }
        if (-not (Entry-Exists ($entry.FullName + '.mcmeta'))) {
            $stripNoMeta += ($entry.FullName + ' ' + $w + 'x' + $h)
        }
    }
    Check 'every multi-frame texture ships its .mcmeta (else it renders as one smeared static sprite)' ($stripNoMeta.Count -eq 0) (($stripNoMeta | Select-Object -First 4) -join ' ; ')

    # A UTF-8 BOM in front of a resource makes strict readers fail: Mixin (Gson) reports
    # "Expected BEGIN_OBJECT but was STRING at line 1 column 1" and the CLIENT CRASHES before the title
    # screen (2026-10-08: pifu.mixins.json shipped with a BOM and did exactly that). PowerShell's
    # ConvertFrom-Json tolerates a BOM, so a byte-level check is the only thing that catches it.
    $bomFiles = @()
    foreach ($entry in $zip.Entries) {
        if (-not $entry.FullName.EndsWith('.json')) { continue }
        $stream = $entry.Open()
        try {
            $head = New-Object byte[] 3
            $read = $stream.Read($head, 0, 3)
        } finally { $stream.Close() }
        if ($read -eq 3 -and $head[0] -eq 0xEF -and $head[1] -eq 0xBB -and $head[2] -eq 0xBF) {
            $bomFiles += $entry.FullName
        }
    }
    Check 'no shipped json starts with a UTF-8 BOM (Mixin refuses to parse those -> hard crash)' ($bomFiles.Count -eq 0) (($bomFiles | Select-Object -First 4) -join ' ; ')

    Check 'retired hat pool cover is gone' (-not (Entry-Exists 'assets/hats/textures/gui/loot/hat_pool_cover.png'))

    Check 'hat rarity table is shipped' (Entry-Exists 'data/hats/rarity/hat_rarity.json')
    Check 'hat advancement data is shipped' ((Count-Entries 'data/hats/advancements/' '.json') -ge 9)

    $missingSkinModel = @()
    foreach ($id in $hatIds) {
        $p = 'assets/hats/skin_models/' + $id + '.json'
        if (-not (Entry-Exists $p)) { $missingSkinModel += $id }
    }
    Check 'every hat has its migrated skin_models json' ($missingSkinModel.Count -eq 0) (($missingSkinModel | Select-Object -First 5) -join ',')

    # ------------------------- 4b. official `back` cosmetics (main mod >= 1.1.51, adapted 2026-10-07)
    # The 8 formerly body-anchored hats moved to the main mod's first-class `back` type: their models
    # live in assets/hats/models/item/skins/back/, are positioned by display.fixed (the back layer draws
    # with ItemDisplayContext.FIXED at the torso), carry no hats:anchor key, and are named through
    # skin.habitrain_lottery.back.<id>. The registrar MUST keep the version gate, so a main mod older
    # than 1.1.51 still registers these as hats instead of throwing "Unsupported skin type" for the batch.
    $backExpected = @('backpack', 'crimson_moon_semblance', 'staff_of_homa', 'war_god_blade',
        'wolf_gravestone', 'ring_of_the_end', 'pifu_11_totem',
        'pifu_daimao_badge', 'pifu_fanqie_totem', 'pifu_bailuo_totem', 'pifu_succubus_tail',
        'pifu_rival_totem', 'pifu_brave_sword_back', 'pifu_laowang_totem', 'pifu_changsheng_totem', 'pifu_yuebing_totem', 'pifu_pingguo_totem', 'pifu_kg_totem',
        'pifu_youmu_totem', 'pifu_xiaohua_totem')
    $backMissingModel = @()
    $backMissingTexture = @()
    $backNoFixed = @()
    $backAnchorLeft = @()
    $backMissingName = @()
    $backLangZh = (Read-EntryText 'assets/hats/lang/zh_cn.json') | ConvertFrom-Json
    $backLangEn = (Read-EntryText 'assets/hats/lang/en_us.json') | ConvertFrom-Json
    foreach ($id in $backExpected) {
        $modelPath = 'assets/hats/models/item/skins/back/' + $id + '.json'
        if (-not (Entry-Exists $modelPath)) { $backMissingModel += $id; continue }
        $modelText = Read-EntryText $modelPath
        if ($modelText -notmatch '"fixed"') { $backNoFixed += $id }
        if ($modelText -match 'hats:anchor') { $backAnchorLeft += $id }
        if (-not (Entry-Exists ('assets/hats/textures/item/skins/back/' + $id + '.png'))) { $backMissingTexture += $id }
        $nameKey = 'skin.habitrain_lottery.back.' + $id
        if (-not $backLangZh.PSObject.Properties[$nameKey] -or -not $backLangEn.PSObject.Properties[$nameKey]) {
            $backMissingName += $id
        }
    }
    Check 'back cosmetics: all 8 official back models are shipped' ($backMissingModel.Count -eq 0) ($backMissingModel -join ',')
    Check 'back cosmetics: every back model has its texture' ($backMissingTexture.Count -eq 0) ($backMissingTexture -join ',')
    Check 'back cosmetics: every back model is positioned by display.fixed' ($backNoFixed.Count -eq 0) ($backNoFixed -join ',')
    Check 'back cosmetics: no leftover hats:anchor in the back models' ($backAnchorLeft.Count -eq 0) ($backAnchorLeft -join ',')
    Check 'back cosmetics: skin.habitrain_lottery.back.<id> exists in both languages' ($backMissingName.Count -eq 0) ($backMissingName -join ',')
    Check 'back cosmetics: no back model ships an _in_hand variant' ((Count-Entries 'assets/hats/models/item/skins/back/' '_in_hand.json') -eq 0)
    Check 'registrar registers the official back type' ($regText.Contains('registerBackSkins'))
    Check 'registrar gates the back type on the main mod version' `
        ($regText.Contains('backTypeSupported') -and $regText.Contains('habitrain_lottery'))

    # every model is positioned (inherits hatparent, or ships its own display.head),
    # and every texture it references really exists in the jar.
    $noParent = @()
    $missingTex = @()
    $texRefPattern = [regex]'hats:item/hats/([A-Za-z0-9_./-]+)'
    foreach ($name in (Get-EntryNames 'assets/hats/skin_models/' '.json')) {
        $text = Read-EntryText $name
        if ($null -eq $text) { continue }
        if ((-not $text.Contains('"parent"')) -and (-not $text.Contains('"head"'))) { $noParent += $name }
        foreach ($m in $texRefPattern.Matches($text)) {
            $texName = $m.Groups[1].Value
            if (-not (Entry-Exists ('assets/hats/textures/item/hats/' + $texName + '.png'))) {
                $missingTex += ($name + ' -> ' + $texName)
            }
        }
    }
    Check 'every hat model is positioned (parent or its own display.head)' ($noParent.Count -eq 0) (($noParent | Select-Object -First 3) -join ',')
    Check 'every referenced hat texture exists in the jar' ($missingTex.Count -eq 0) (($missingTex | Select-Object -First 3) -join ' ; ')

    # every hat model must reference exactly the hats:item/hats/<something> namespace
    # (utility models haticon / hatparent / hatparent2 / skin_stub are not hats and are skipped)
    $badTexNamespace = @()
    foreach ($name in (Get-EntryNames 'assets/hats/skin_models/' '.json')) {
        $id = $name.Substring('assets/hats/skin_models/'.Length)
        $id = $id.Substring(0, $id.Length - '.json'.Length)
        if ($blacklist -contains $id) { continue }
        $text = Read-EntryText $name
        if ($null -eq $text) { continue }
        if ($text -match '"textures"') {
            $block = [regex]::Match($text, '"textures"\s*:\s*\{[^}]*\}').Value
            if ($block -match '"[a-z0-9_]+:(?!item/hats/)[A-Za-z0-9_./-]+"') { $badTexNamespace += $name }
        }
    }
    Check 'hat models only reference the hats:item/hats/ namespace' ($badTexNamespace.Count -eq 0) (($badTexNamespace | Select-Object -First 3) -join ',')

    # ------------------------------------------------- 5. hat translation keys
    $hatLangZh = (Read-EntryText 'assets/hats/lang/zh_cn.json') | ConvertFrom-Json
    $hatLangEn = (Read-EntryText 'assets/hats/lang/en_us.json') | ConvertFrom-Json
    $hatKeysZh = New-Object 'System.Collections.Generic.HashSet[string]'
    foreach ($p in $hatLangZh.PSObject.Properties) { [void]$hatKeysZh.Add($p.Name) }
    $hatKeysEn = New-Object 'System.Collections.Generic.HashSet[string]'
    foreach ($p in $hatLangEn.PSObject.Properties) { [void]$hatKeysEn.Add($p.Name) }
    $missingItemKey = @()
    $missingSkinKey = @()
    foreach ($id in $hatIds) {
        if (-not $hatKeysZh.Contains('item.hats.' + $id)) { $missingItemKey += ('zh:' + $id) }
        if (-not $hatKeysEn.Contains('item.hats.' + $id)) { $missingItemKey += ('en:' + $id) }
        if (-not $hatKeysZh.Contains('screen.sre.skins.hat.' + $id + '.name')) { $missingSkinKey += ('zh:' + $id) }
        if (-not $hatKeysEn.Contains('screen.sre.skins.hat.' + $id + '.name')) { $missingSkinKey += ('en:' + $id) }
    }
    Check 'every hat has item.hats.<id> name in both languages' ($missingItemKey.Count -eq 0) (($missingItemKey | Select-Object -First 5) -join ',')
    Check 'every hat has screen.sre.skins.hat.<id>.name in both languages' ($missingSkinKey.Count -eq 0) (($missingSkinKey | Select-Object -First 5) -join ',')

    # no orphan translation / rarity entries pointing at hats that do not exist
    # (the utility models haticon / hatparent / hatparent2 legitimately have translated names)
    $orphanLang = @()
    foreach ($p in $hatLangZh.PSObject.Properties) {
        if ($p.Name.StartsWith('screen.sre.skins.hat.')) {
            $id = $p.Name.Substring('screen.sre.skins.hat.'.Length)
            $id = $id.Substring(0, $id.Length - '.name'.Length)
            if ($blacklist -contains $id) { continue }
            if (-not ($hatIds -contains $id)) { $orphanLang += $id }
        }
    }
    Check 'no orphan hat skin translation keys' ($orphanLang.Count -eq 0) (($orphanLang | Select-Object -First 5) -join ',')

    $rarityText = Read-EntryText 'data/hats/rarity/hat_rarity.json'
    $rarity = $rarityText | ConvertFrom-Json
    $orphanRarity = @()
    foreach ($p in $rarity.PSObject.Properties) {
        if (-not ($hatIds -contains $p.Name)) { $orphanRarity += $p.Name }
    }
    Check 'no orphan rarity entries' ($orphanRarity.Count -eq 0) (($orphanRarity | Select-Object -First 5) -join ',')

    # ------------------------------------------------- 6. weapon skins
    $weaponRefs = New-Object System.Collections.ArrayList
    foreach ($type in @('knife', 'revolver', 'bat', 'grenade')) {
        $prefix = 'assets/starrailexpress/models/item/skins/' + $type + '/'
        foreach ($name in (Get-EntryNames $prefix '.json')) {
            $id = $name.Substring($prefix.Length)
            $id = $id.Substring(0, $id.Length - '.json'.Length)
            if ($id.EndsWith('_in_hand')) { continue }
            # The registrar accepts our own prefixes only (efikt_ = Efikt's submissions, pifu_ = the rest).
            if (-not ($id.StartsWith('efikt_') -or $id.StartsWith('pifu_'))) { continue }
            if (($type + '/' + $id) -eq 'grenade/efikt_lei') { continue }
            [void]$weaponRefs.Add($type + '/' + $id)
        }
    }
    Check 'registered weapon skins: not below the ported baseline (32)' ($weaponRefs.Count -ge $BASE_WEAPON_SKINS) ("count=" + $weaponRefs.Count)
    Check 'weapon model assets: jar matches source' ((Count-Entries 'assets/starrailexpress/models/' '.json') -eq (Count-Source 'assets\starrailexpress\models' '.json'))
    Check 'weapon model assets: not below the ported baseline' ((Count-Entries 'assets/starrailexpress/models/' '.json') -ge $BASE_WEAPON_MODELS)

    $missingWeaponInHand = @()
    foreach ($ref in $weaponRefs) {
        $parts = $ref.Split('/')
        $p = 'assets/starrailexpress/models/item/skins/' + $parts[0] + '/' + $parts[1] + '_in_hand.json'
        if (-not (Entry-Exists $p)) { $missingWeaponInHand += $ref }
    }
    Check 'every weapon skin except efikt_lei has an _in_hand model' ($missingWeaponInHand.Count -eq 0) (($missingWeaponInHand | Select-Object -First 5) -join ',')

    # weapon models must not inherit a hat parent, and must reference their own texture
    $weaponBadParent = @()
    $weaponMissingTex = @()
    foreach ($ref in $weaponRefs) {
        $parts = $ref.Split('/')
        $modelPath = 'assets/starrailexpress/models/item/skins/' + $parts[0] + '/' + $parts[1] + '.json'
        $text = Read-EntryText $modelPath
        if ($null -eq $text) { continue }
        if ($text.Contains('hats:item/hatparent')) { $weaponBadParent += $ref }
        $block = [regex]::Match($text, '"textures"\s*:\s*\{[^}]*\}').Value
        foreach ($m in [regex]::Matches($block, '"[a-z0-9_]+:([A-Za-z0-9_./-]+)"')) {
            $texPath = $m.Groups[1].Value
            if (-not (Entry-Exists ('assets/starrailexpress/textures/' + $texPath + '.png'))) {
                $weaponMissingTex += ($ref + ' -> ' + $texPath)
            }
        }
    }
    Check 'weapon skins are not parented to a hat model' ($weaponBadParent.Count -eq 0) (($weaponBadParent | Select-Object -First 3) -join ',')
    Check 'every referenced weapon texture exists in the jar' ($weaponMissingTex.Count -eq 0) (($weaponMissingTex | Select-Object -First 3) -join ' ; ')

    # 2026-10-03 owner rule: our own skins (pifu_*) use the third-person pose, i.e. their first-person
    # slots are the third-person ones. Efikt's submissions stay EXACTLY as submitted (owner: do not touch
    # Efikt), so
    # they are not covered. Hats are a different case too -- they hang on the head/body through their own
    # anchors. Texture-only skins have no display of their own: they inherit the host template.
    function Compare-PoseSlot {
        param($A, $B)
        if (($null -eq $A) -ne ($null -eq $B)) { return $false }
        if ($null -eq $A) { return $true }
        foreach ($field in @('rotation', 'translation', 'scale', 'right_rotation')) {
            $va = $A.$field
            $vb = $B.$field
            if (($null -eq $va) -ne ($null -eq $vb)) { return $false }
            if ($null -eq $va) { continue }
            if (($va -join ',') -ne ($vb -join ',')) { return $false }
        }
        return $true
    }
    $batFpRight = '{"rotation": [45,90,0], "translation": [1.13,5.7,1.13], "scale": [0.8,0.8,0.8]}' | ConvertFrom-Json
    $batFpLeft = '{"rotation": [45,-90,0], "translation": [1.13,5.7,1.13], "scale": [0.8,0.8,0.8]}' | ConvertFrom-Json
    # Only these bats were re-posed to the vanilla bat standard at the owner's request
    # (2026-10-11); every other bat keeps first == third.
    $vanillaBatIds = @('pifu_repent_rod', 'pifu_ruby', 'pifu_pearl_emperor')
    $knifeFpRight = '{"rotation": [-45,-90,45], "translation": [1.13,3.2,1.13], "scale": [0.6,0.6,0.6]}' | ConvertFrom-Json
    $knifeFpLeft = '{"rotation": [-45,90,-45], "translation": [1.13,3.2,1.13], "scale": [0.6,0.6,0.6]}' | ConvertFrom-Json
    # 2026-11-14: pifu_marlin_rifle (MoAEv's lever-action rifle) ships its OWN first-person pose
    # (translation [-2.25,5.25,3.25] / scale 0.5), which is deliberately different from its third
    # person pose -- the author positioned it for a long rifle, so both slots stay verbatim.
    $ownerPosedIds = @('pifu_awp', 'pifu_brave_sword', 'pifu_left_turn_sign', 'pifu_marlin_rifle',
        # 2026-12-07: the optimisation pass added explicit first/third person poses for these two
        # non-knife weapons (they previously had no display block at all). Both slots are kept
        # verbatim from that export, so the pose comparison is skipped for them.
        'pifu_green_feather_racket', 'pifu_chemical_grenade')
    # 2026-11-08: bone-driven (tacz class) skins take their in-hand pose from OUR renderer, not from
    # display.* -- display only drives the 2D icon there. The MCS2 set (pifu_mcs_*) always was like
    # that; the DeltaForce melee set (pifu_df_*) is the same kind of pack (TaCZ six-node rig), so it
    # joins the same exemption instead of being judged as a vanilla knife model.
    # 2026-11-14: pifu_yzm* (YZM-64 bone-driven revolver skin) is the same class of asset -- a
    # TaCZ rig rendered by com.pifu.knife, so its in-hand pose comes from our renderer too.
    $boneDrivenPrefixes = @('pifu_mcs_', 'pifu_df_', 'pifu_yzm', 'pifu_rsh12', 'pifu_ayy_deagle')
    function Test-BoneDrivenSkin {
        param($Id)
        # accepts either a bare skin id ("pifu_df_mercy") or a full entry path
        foreach ($prefix in $boneDrivenPrefixes) {
            if ($Id -like ('*' + $prefix + '*')) { return $true }
        }
        return $false
    }
    $weaponPoseBad = @()
    foreach ($ref in $weaponRefs) {
        $parts = $ref.Split('/')
        if ($parts[1] -notlike 'pifu_*') { continue }        # Efikt's submissions stay as submitted
        $text = Read-EntryText ('assets/starrailexpress/models/item/skins/' + $parts[0] + '/' + $parts[1] + '.json')
        if ($null -eq $text) { continue }
        try { $model = $text | ConvertFrom-Json } catch { continue }
        if ($null -eq $model.display) { continue }
        $isVanillaBat = ($parts[0] -eq 'bat') -and ($vanillaBatIds -contains $parts[1])
        # 2026-10-11 owner re-authored this model in Blockbench (awm.zip) and asked us to keep
        # its display verbatim, so the pose comparison is skipped for it.
        if ($ownerPosedIds -contains $parts[1] -or (Test-BoneDrivenSkin $parts[1])) { continue }
        if ($parts[0] -eq 'knife' -or $isVanillaBat) {
            # 2026-10-11 owner decision: knives use the VANILLA knife first-person pose verbatim
            # (rot [-45,-90,45] / trans [1.13,3.2,1.13] / scale 0.6), not their third-person pose.
            if ($isVanillaBat) {
                $rightOk = Compare-PoseSlot $batFpRight $model.display.firstperson_righthand
                $leftOk = Compare-PoseSlot $batFpLeft $model.display.firstperson_lefthand
            } else {
                $rightOk = Compare-PoseSlot $knifeFpRight $model.display.firstperson_righthand
                $leftOk = Compare-PoseSlot $knifeFpLeft $model.display.firstperson_lefthand
            }
        } else {
            $rightOk = Compare-PoseSlot $model.display.thirdperson_righthand $model.display.firstperson_righthand
            $leftOk = Compare-PoseSlot $model.display.thirdperson_lefthand $model.display.firstperson_lefthand
        }
        if (-not ($rightOk -and $leftOk)) { $weaponPoseBad += $ref }
    }
    Check 'our own weapon skins (pifu_*) pose rule (knives: vanilla knife first-person pose; others: third-person in first person)' ($weaponPoseBad.Count -eq 0) (($weaponPoseBad | Select-Object -First 4) -join ',')

    # 2026-10-01: a model with no "elements" cannot be drawn by itself. Raw Blockbench exports of a
    # picture-only skin say "parent": "minecraft:item/generated" while naming the texture "0", and
    # item/generated draws only "layer0" -- so the skin was invisible in game (knife/pifu_shen_lan).
    # Such a model must instead inherit a host weapon template and draw itself through layer0.
    #
    # 2026-10-03: a model covered by a geometry file (assets/pifu/geometry/<type>/<id>.json) is drawn by
    # PifuMeshModel instead, so its base model legitimately carries no elements of its own.
    $geometryFiles = @{}
    foreach ($entry in $zip.Entries) {
        if ($entry.FullName -match '^assets/pifu/geometry/([^/]+)/([^/]+)\.json$') {
            $geometryFiles[($Matches[1] + '/' + $Matches[2])] = $entry.FullName
        }
    }
    $weaponUndrawable = @()
    $weaponTextureOnlyPose = @()
    $textureOnlyCount = 0
    foreach ($ref in $weaponRefs) {
        if ($geometryFiles.ContainsKey($ref)) { continue }        # drawn by the geometry renderer instead
        $parts = $ref.Split('/')
        $text = Read-EntryText ('assets/starrailexpress/models/item/skins/' + $parts[0] + '/' + $parts[1] + '.json')
        if ($null -eq $text) { continue }
        if ($text -match '"elements"') { continue }
        # bone-driven (tacz) skins draw through the rig renderer; the base model only carries the GUI icon
        if (Test-BoneDrivenSkin $parts[1]) { continue }
        $textureOnlyCount++
        $parentOk = [regex]::IsMatch($text, '"parent"\s*:\s*"wathe:item/')
        $layer0Ok = [regex]::IsMatch($text, '"layer0"\s*:\s*"')
        if ((-not $parentOk) -or (-not $layer0Ok)) { $weaponUndrawable += $ref }
        # the pose comes from the template; an own display block would override it and mismatch
        # every other skin of the same type.
        if ($text -match '"display"') { $weaponTextureOnlyPose += $ref }
    }
    Check 'every weapon model is drawable (elements, or a host template + layer0)' ($weaponUndrawable.Count -eq 0) (($weaponUndrawable | Select-Object -First 3) -join ',')
    Check 'texture-only weapon models inherit their hand pose from the template' ($weaponTextureOnlyPose.Count -eq 0) (($weaponTextureOnlyPose | Select-Object -First 3) -join ',')
    Check 'texture-only weapon skins are still shipped (efikt_* set)' ($textureOnlyCount -ge 5) ("count=" + $textureOnlyCount)

    # regression: the skin fixed on 2026-10-01
    $shenLan = Read-EntryText 'assets/starrailexpress/models/item/skins/knife/pifu_shen_lan.json'
    # 2026-10-20: the owner replaced shenlan with a custom-geometry model, so accept either
    # the original texture-only form (template + layer0) or an own element model.
    Check 'knife/pifu_shen_lan draws itself through the knife template' ($null -ne $shenLan -and (($shenLan.Contains('wathe:item/template_knife') -and $shenLan.Contains('"layer0"')) -or $shenLan.Contains('"elements"')))

    $weaponLangZh = (Read-EntryText 'assets/pifu/lang/zh_cn.json') | ConvertFrom-Json
    $weaponLangEn = (Read-EntryText 'assets/pifu/lang/en_us.json') | ConvertFrom-Json
    # The private (DeltaForce) set keeps its names in its own namespace lang file. The client loads the
    # lang file of every namespace into one global key map, so those keys resolve exactly the same way.
    $privateLangZh = Read-EntryText 'assets/pifu_df/lang/zh_cn.json'
    $privateLangEn = Read-EntryText 'assets/pifu_df/lang/en_us.json'
    $weaponKeysZh = New-Object 'System.Collections.Generic.HashSet[string]'
    foreach ($p in $weaponLangZh.PSObject.Properties) { [void]$weaponKeysZh.Add($p.Name) }
    if ($null -ne $privateLangZh) {
        foreach ($p in (($privateLangZh | ConvertFrom-Json).PSObject.Properties)) { [void]$weaponKeysZh.Add($p.Name) }
    }
    $weaponKeysEn = New-Object 'System.Collections.Generic.HashSet[string]'
    foreach ($p in $weaponLangEn.PSObject.Properties) { [void]$weaponKeysEn.Add($p.Name) }
    if ($null -ne $privateLangEn) {
        foreach ($p in (($privateLangEn | ConvertFrom-Json).PSObject.Properties)) { [void]$weaponKeysEn.Add($p.Name) }
    }
    $missingWeaponKey = @()
    foreach ($ref in $weaponRefs) {
        $parts = $ref.Split('/')
        foreach ($kind in @('name', 'desc')) {
            $key = 'screen.sre.skins.' + $parts[0] + '.' + $parts[1] + '.' + $kind
            if (-not $weaponKeysZh.Contains($key)) { $missingWeaponKey += ('zh:' + $key) }
            if (-not $weaponKeysEn.Contains($key)) { $missingWeaponKey += ('en:' + $key) }
        }
    }
    Check 'every weapon skin has name+desc in both languages' ($missingWeaponKey.Count -eq 0) (($missingWeaponKey | Select-Object -First 5) -join ',')

    # ------------------------------------------------- 7. namespace hygiene
    Check 'no asset is shipped into the host namespace habitrain_lottery' ((Count-Entries 'assets/habitrain_lottery/' '.json') -eq 0)
    Check 'no jar entry sits in the retired starrailexpress texture/item/hat icon dir' ((Count-Entries 'assets/starrailexpress/textures/item/hat/' '.png') -eq 0)

    # ------------------------------------------------- 8. crate auto-pool writer
    Check 'CratePoolAutoConfig class is shipped' (Entry-Exists 'com/pifu/compat/CratePoolAutoConfig.class')
    $crateText = Read-EntryLatin1 'com/pifu/compat/CratePoolAutoConfig.class'
    Check 'crate auto-config writes through the host crate service' ($crateText.Contains('com/habitrain/lottery/api/bridge/CrateConfigurationApi'))
    Check 'crate auto-config only touches this mod''s skins (providerOf)' ($crateText.Contains('providerOf'))
    Check 'crate auto-config uses the public skin catalogue' ($crateText.Contains('com/habitrain/lottery/api/skin/HabiSkinApi'))
    Check 'crate auto-config does not touch retired host API' (-not $crateText.Contains('com/habitrain/lottery/config/'))

    $configText = Read-EntryLatin1 'com/pifu/Config.class'
    $missingOptions = @()
    # 2026-10-07 architecture convergence: the switch list is down to the ones that still DO something --
    # the two hat-render switches plus the crate/pool group. The retired switches (enableHats/enableMobHats/
    # enablePlayerHats/mobHatSpawnChance/hatMode/honorSreHatRules/mirrorHostEquippedHat/enableHatGui/
    # enableHatFrameAnimation/hatFrameTicksPerFrame/hatFramePingPong) must be GONE from the class.
    foreach ($option in @('autoCratePool', 'forceCrateWeights', 'cratePoolPrismaticAllQualities', 'crateWeightHat',
            'crateWeightWeapon', 'crateExtraRewards', 'crateExtraAppleWeight', 'crateExtraAppleAmount',
            'crateExtraCardKind', 'crateExtraCardWeight', 'crateExtraCardAmount',
            'hideBackAccessoriesOnHead', 'weaponCrateKnife', 'weaponCrateRevolver', 'weaponCrateBat',
            'weaponCrateGrenade', 'playerOnlyHats')) {
        if (-not $configText.Contains($option)) { $missingOptions += $option }
    }
    Check 'config exposes every documented switch' ($missingOptions.Count -eq 0) ($missingOptions -join ',')

    $retiredOptions = @()
    foreach ($option in @('enableHats', 'enableMobHats', 'enablePlayerHats', 'mobHatSpawnChance', 'hatMode',
            'honorSreHatRules', 'mirrorHostEquippedHat', 'enableHatGui', 'enableHatFrameAnimation',
            'hatFrameTicksPerFrame', 'hatFramePingPong')) {
        if ($configText.Contains($option)) { $retiredOptions += $option }
    }
    Check 'config no longer ships the retired switches' ($retiredOptions.Count -eq 0) ($retiredOptions -join ',')

    # Weapon skins are split by weapon type across the coloured crates (knife/revolver/bat/grenade), while hats
    # keep going by rarity. The four per-type crate ids therefore have to be read by the auto-pool writer, and
    # the red crate (crimson) must be refused instead of silently accepted.
    $missingWeaponCrateKeys = @()
    foreach ($option in @('weaponCrateKnife', 'weaponCrateRevolver', 'weaponCrateBat', 'weaponCrateGrenade')) {
        if (-not $crateText.Contains($option)) { $missingWeaponCrateKeys += $option }
    }
    Check 'crate auto-config reads the per-type weapon crate settings' ($missingWeaponCrateKeys.Count -eq 0) ($missingWeaponCrateKeys -join ',')
    Check 'crate auto-config refuses the red crate for our entries' ($crateText.Contains('crimson'))

    # Back accessories are drawn on the torso by HatRenderLayer, so the head copy other mods draw for the
    # same equipped hat has to be suppressed (habitrain_skins' HatPlayerLayer does exactly that).
    Check 'back-accessory head guard is shipped' (Entry-Exists 'com/pifu/compat/BackAccessoryHeadGuard.class')
    Check 'head guard is wired into the virtual hat layer' ((Read-EntryLatin1 'com/pifu/client/PifuRenderBindings.class').Contains('BackAccessoryHeadGuard'))
    Check 'head guard is wired into the physical head layer' ($bindings.Contains('isOwnHatInHeadSlot'))
    Check 'head guard is config-gated (no hard-coded behaviour)' ((Read-EntryLatin1 'com/pifu/compat/BackAccessoryHeadGuard.class').Contains('hideBackAccessoriesOnHead'))

    # ------------------------------- own-state / SRE mechanisms (RETIRED 2026-10-07)
    # Architecture convergence (owner-approved): the whole "second mechanism" is gone -- own render state
    # (HatPart*), own network channel, own save/unlock line, own hat GUI, the wardrobe mirror bridge and the
    # SRE bridge (SreHatRules / HatHidingSwitch / the four pifu.sre mixins). Equipment is done by the main mod
    # (bridge/InventorySkinApplier + SkinStateCoordinator) and world rendering by the upstream hat line.
    $retiredClasses = @(
        'com/pifu/compat/HabiEquipBridge.class',
        'com/pifu/compat/SreHatRules.class',
        'com/pifu/compat/SreHatClientBridge.class',
        'com/pifu/compat/SreHatRenderHook.class',
        'com/pifu/compat/HatHidingSwitch.class',
        'com/pifu/common/hat/HatPart.class',
        'com/pifu/common/hat/HatPartCapability.class',
        'com/pifu/common/hat/HatPartEvents.class',
        'com/pifu/common/hat/HatManager.class',
        'com/pifu/common/hat/HatFrames.class',
        'com/pifu/common/network/HatPacketHandler.class',
        'com/pifu/common/server/ServerHatHandler.class',
        'com/pifu/common/capability/HatLoginHandler.class',
        'com/pifu/common/capability/HatDataCapability.class',
        'com/pifu/common/spawn/HatSpawnHandler.class',
        'com/pifu/client/HatsClient.class',
        'com/pifu/client/gui/HatScreen.class',
        'com/pifu/client/render/helper/HatRendererHelper.class',
        'com/pifu/client/render/helper/HatMarqueeHelper.class',
        'com/pifu/client/render/helper/individual/PlayerHatHelper.class'
    )
    $stillThere = @()
    foreach ($c in $retiredClasses) { if (Entry-Exists $c) { $stillThere += $c } }
    Check 'retired own-state / SRE / GUI / per-entity-helper classes are gone' ($stillThere.Count -eq 0) ($stillThere -join ',')

    # The one exception that stays: the body-anchor guard + our thin body-only render layer.
    $guard = Read-EntryLatin1 'com/pifu/compat/BackAccessoryHeadGuard.class'
    Check 'body-anchor guard decides by the model anchor only' ($guard.Contains('isBodyAccessory') -and $guard.Contains('isOwnHatInHeadSlot'))
    Check 'guard no longer cancels head hats (main mod draws them)' (-not $guard.Contains('isDrawnByThisMod'))
    Check 'guard reads the upstream hat source for body accessories' ($guard.Contains('HostHatClientStack'))
    Check 'render layer only draws body anchors (main mod draws the rest)' ((Read-EntryLatin1 'com/pifu/client/render/HatRenderLayer.class').Contains('HatAnchorHelper') -and (Read-EntryLatin1 'com/pifu/client/render/HatRenderLayer.class').Contains('class_1304'))
    Check 'render layer reads the upstream hat source first (same source as the world line)' ((Read-EntryLatin1 'com/pifu/client/render/HatRenderLayer.class').Contains('HostHatClientStack'))
    Check 'render layer reads the main mod preview stack for the wardrobe' ((Read-EntryLatin1 'com/pifu/client/render/HatRenderLayer.class').Contains('MainModPreview'))
    Check 'render diagnostics helper is shipped (temporary, removed once stable)' (Entry-Exists 'com/pifu/client/render/HatRenderDiagnostics.class')

    # 2026-10-07 architecture convergence: every assertion that used to inspect the own-state bridge
    # (HabiEquipBridge) / own render state (HatPart) / SRE bridge was dropped together with those classes.
    # Their replacement is the single "retired classes are gone" check above plus the body-only layer checks.

    # 2026-09-30: a hat equipped back in the old "hat" era (the mod's own retired hats_hat_data_v2 slot, or
    # the old SRE hat panel line) stayed on the player's head next to the wardrobe hat, so switching hats
    # in the wardrobe left TWO hats on - one from the old version and one from the new one. The wardrobe is
    # now the only authoritative line: the bridge marks the render state as "wardrobe line known" (synced
    # to clients), and nothing from the old lines may render once that mark is set.
    $hatPart = Read-EntryLatin1 'com/pifu/common/hat/HatPart.class'
    # 2026-10-01: the guard no longer depends on "the bridge answered first" (that ordering assumption is
    # exactly how the old hat came back on login); with the wardrobe line enabled the legacy record is
    # never rehydrated AND is erased from the save.
    # A conflicting skin id (habitrain_skins owns hat/traffic_cone) must never be mirrored as this mod's
    # own item, or the same hat is drawn twice with two different models.
    $registrar = Read-EntryLatin1 'com/pifu/compat/PifuSkinRegistrar.class'
    Check 'skin registrar records the hat skins this mod really registered' ($registrar.Contains('isOwnHatSkin') -and $registrar.Contains('hasRecordedHatSkins'))
    # Both duplicate head draws are suppressed for every hat this mod draws (not just back accessories):
    # habitrain_skins' HatPlayerLayer and the vanilla CustomHeadLayer.
    $guard = Read-EntryLatin1 'com/pifu/compat/BackAccessoryHeadGuard.class'
    Check 'the pack hat layer only cancels body accessories' ((Read-EntryLatin1 'com/pifu/client/PifuRenderBindings.class').Contains('isBodyAccessoryEntity') -and -not (Read-EntryLatin1 'com/pifu/client/PifuRenderBindings.class').Contains('isDrawnByThisMod'))
    Check 'every own-namespace hat is hidden from the vanilla head slot layer' ($guard.Contains('isOwnHatInHeadSlot'))
    # 2026-09-30: the wardrobe (key N) preview model showed TWO hats - the equipped one (drawn by this mod)
    # and the previewed one the host temporarily puts into the head slot. The host suppresses the upstream
    # hat layers by turning on SREClientConfig.hideAllHats (see PlayerPreview#render), and habitrain_skins
    # as well as SRE honour it; this mod is a hat layer too, so it has to honour the same switch.
    $hideSwitch = Read-EntryLatin1 'com/pifu/compat/HatHidingSwitch.class'
    # 2026-09-30: skill adaptation (disguise / fixed skin / follow-the-displayed-identity / own-hat-only /
    # lobby) used to come for free from SRE's getDisplayedHatSkinName in the old version. It now lives in
    # SreHatRules and must be gated by the honorSreHatRules switch, with the SRE-side signals present.
    $rules = Read-EntryLatin1 'com/pifu/compat/SreHatRules.class'
    # 2026-10-07 architecture convergence (owner-approved): the render layer ONLY handles body anchors
    # ("hats:anchor": "body"). Head hats and weapons are equipped AND drawn by the main mod
    # (bridge/InventorySkinApplier writes the substrate item into the inventory slot and re-asserts it
    # every server tick; the main mod draws it through its own item pipeline). So the layer reads the
    # head-slot item + the anchor, and must NOT touch the retired own-state / SRE / frame mechanisms.
    # NOTE: Minecraft method names are remapped to intermediary (method_xxx) in the built jar, so this
    # asserts on our own class (HatAnchorHelper) plus the remap-stable EquipmentSlot type (class_1304)
    # that only a head-slot read produces.
    Check 'render layer only draws body anchors (main mod draws the rest)' ((Read-EntryLatin1 'com/pifu/client/render/HatRenderLayer.class').Contains('HatAnchorHelper') -and (Read-EntryLatin1 'com/pifu/client/render/HatRenderLayer.class').Contains('class_1304'))
    Check 'render layer reads the main mod preview stack for the wardrobe' ((Read-EntryLatin1 'com/pifu/client/render/HatRenderLayer.class').Contains('MainModPreview'))
    # 2026-09-30: the owner asked for a player-only hat system - mobs no longer wear hats (reversible through
    # Config.playerOnlyHats), which also parks the kill-a-hatted-mob unlock path.
    # 2026-10-07: the SRE hiding switch is retired (the main mod takes over the SRE skin screen), so the
    # render layer must not read it any more; body anchors are decided by the model's own "hats:anchor".

    # 2026-10-01: the per-player hat state packet used to be DROPPED whenever the subject entity was not
    # loaded on the receiving client (different match/dimension), so observers kept drawing the previous
    # hat -- and that stale state also suppressed the host's own (correct) layer. The fix keeps such
    # packets in a pending table and pushes the state again when tracking starts.

    # 2026-10-01 (2nd): the per-player "wardrobe line known" flag arrives with the sync packet, so a client
    # joining the server could still fall back to the RETIRED SRE hat panel line for a second and draw the
    # hat the player replaced long ago (measured: the client log drew hats:antlers while the wardrobe said
    # druid_antlers_rare). The server now tells the client up front whether the wardrobe is authoritative.

    # The bundled hat GUI (default key H) is disabled by default, but only by a switch: the screen and the
    # keybind must stay in the jar (the author asked to turn the feature off, not to delete it), and the
    # client entrypoint must actually read the switch instead of registering the key unconditionally.
    # The browse-only screen must not be able to put a second hat on the player: its actions are gated and
    # the render layer skips the preview entity, so no hat is drawn there either.

    # Frame-by-frame hat animation (<id>__f1 / __f2 ...). The frames are ordinary items so Minecraft bakes
    # them, but they must never surface as their own hat or skin: the wardrobe/crate pool has to keep
    # showing exactly one entry per hat.
    $langZhForFrames = Read-EntryText 'assets/hats/lang/zh_cn.json'
    $frameEntries = @()
    foreach ($entry in $zip.Entries) {
        if ($entry.FullName -match '^assets/hats/models/item/([^/]+__f[0-9]+)\.json$') {
            $frameEntries += $Matches[1]
            if ($langZhForFrames.Contains('item.hats.' + $Matches[1])) { $frameEntries += ('LANG-LEAK:' + $Matches[1]) }
        }
    }
    Check 'animation frame models ship without their own hat name' (($frameEntries | Where-Object { $_ -like 'LANG-LEAK:*' }).Count -eq 0)

    # ------------------------------------------------- 9. developer guards on the scripts
    # PowerShell 5.1 decodes BOM-less UTF-8 as ANSI: a non-ASCII character inside a tool
    # script silently swallows the following statement. Keep them pure ASCII forever.
    $nonAscii = @()
    foreach ($file in (Get-ChildItem (Join-Path $projectRoot 'tools') -Filter *.ps1 -ErrorAction SilentlyContinue)) {
        $text = [System.IO.File]::ReadAllText($file.FullName, [System.Text.Encoding]::UTF8)
        for ($i = 0; $i -lt $text.Length; $i++) {
            if ([int][char]$text[$i] -gt 126) { $nonAscii += $file.Name; break }
        }
    }
    Check 'every tool script is pure ASCII (PowerShell 5.1 ANSI trap)' ($nonAscii.Count -eq 0) ($nonAscii -join ',')

    # Assigning to a PowerShell automatic variable fails at runtime with VariableNotWritable, and it only
    # shows up when that branch executes ($home/$host broke verification earlier, $pid broke this script).
    # '$null' is deliberately NOT in this list: '$null = <expr>' is the documented way to discard output.
    $readOnlyNames = @('pid', 'home', 'host', 'pshome', 'pwd', 'error', 'input', 'matches', 'args', 'true', 'false', 'this')
    $badAssignments = @()
    foreach ($script in (Get-ChildItem (Join-Path $PSScriptRoot '*.ps1'))) {
        $text = [System.IO.File]::ReadAllText($script.FullName, [System.Text.Encoding]::UTF8)
        foreach ($name in $readOnlyNames) {
            if ($text -match ('\$' + $name + '\s*(=[^=]|\+=|-=|\+\+|--)')) { $badAssignments += ($script.Name + ' -> $' + $name) }
        }
    }
    Check 'no tool script assigns to a read-only PowerShell automatic variable' ($badAssignments.Count -eq 0) ($badAssignments -join ' ; ')

    # ------------------------------------------------- 10. zipfs discipline (crash of 2026-09-28)
    # jdk.zipfs allows ONE FileSystem per jar URI. Fabric's ModContainer.findPath() caches (and never
    # closes) a mod jar's zipfs, so anything else calling FileSystems.newFileSystem() on the same jar
    # throws FileSystemAlreadyExistsException and takes the whole 'main' entrypoint stage down:
    #   Caused by: java.nio.file.FileSystemAlreadyExistsException
    #     at com.pifu.common.registry.HatItemRegistry.getResourcePath(HatItemRegistry.java:73)
    # Keep exactly one zipfs user, and make it reuse an existing instance before creating one.
    $zipfsUsers = @()
    foreach ($cn in $classNames) {
        if ((Read-EntryLatin1 $cn).Contains('newFileSystem')) { $zipfsUsers += $cn }
    }
    Check 'only ModResources may touch the jar filesystem' ($zipfsUsers.Count -eq 1 -and $zipfsUsers[0] -eq 'com/pifu/common/registry/ModResources.class') ($zipfsUsers -join ',')
    Check 'ModResources reuses an existing filesystem before creating one' ((Read-EntryLatin1 'com/pifu/common/registry/ModResources.class').Contains('getFileSystem'))
    Check 'hat item registry goes through ModResources (no blind newFileSystem)' ((Read-EntryLatin1 'com/pifu/common/registry/HatItemRegistry.class').Contains('resolveDir'))
    Check 'skin registrar goes through ModResources (no blind newFileSystem)' ((Read-EntryLatin1 'com/pifu/compat/PifuSkinRegistrar.class').Contains('resolveDir'))

    # The host's own "no such model could be baked" warning runs before baking (380/380 false positives),
    # so the mod ships a client-side diagnostic that asks the host's wardrobe predicate instead.
    Check 'model diagnostic class is shipped' (Entry-Exists 'com/pifu/compat/SkinModelDiagnostic.class')
    Check 'model diagnostic asks the host wardrobe predicate (SkinClient)' ((Read-EntryLatin1 'com/pifu/compat/SkinModelDiagnostic.class').Contains('com/habitrain/lottery/api/skin/client/CustomSkinRenderPipeline'))

    # ------------------------------------------------- 11. model content validity (MC is strict)
    # Minecraft only accepts element rotation angles -45 / -22.5 / 0 / 22.5 / 45 and rejects the WHOLE
    # model otherwise, e.g. what shipped for efikt_katana:
    #   com.google.gson.JsonParseException: Invalid rotation 90.0 found, only -45/-22.5/0/22.5/45 allowed
    # Every face's "#key" must also exist in that model's own "textures" block.
    $allowedAngles = @(-45.0, -22.5, 0.0, 22.5, 45.0)
    $badRotations = @()
    $badTextureRefs = @()
    $modelCount = 0
    foreach ($name in (Get-EntryNames 'assets/' '.json')) {
        if ($name -notmatch '^assets/(hats|starrailexpress)/models/') { continue }
        $modelCount++
        $text = Read-EntryText $name
        if ($null -eq $text) { continue }
        foreach ($m in [regex]::Matches($text, '"angle"\s*:\s*(-?[0-9.]+)')) {
            $v = [double]$m.Groups[1].Value
            if ($allowedAngles -notcontains $v) { $badRotations += ($name + ' angle=' + $v) }
        }
        $keys = @()
        foreach ($k in [regex]::Matches([regex]::Match($text, '"textures"\s*:\s*\{[^}]*\}').Value, '"([A-Za-z0-9_.\-]+)"\s*:')) {
            $keys += $k.Groups[1].Value
        }
        foreach ($r in [regex]::Matches($text, '"texture"\s*:\s*"#([A-Za-z0-9_.\-]+)"')) {
            $key = $r.Groups[1].Value
            # "#missing" is Minecraft's own "no texture" sentinel (Blockbench writes it too) and resolves
            # cleanly to the missing sprite; anything else dangling means the author lost a texture slot.
            if ($key -eq 'missing') { continue }
            if ($keys -notcontains $key) { $badTextureRefs += ($name + ' -> #' + $key) }
        }
    }
    Check 'scanned every shipped model for integrity' ($modelCount -ge 700) ("scanned=" + $modelCount)
    Check 'every element rotation is one Minecraft accepts (-45/-22.5/0/22.5/45)' ($badRotations.Count -eq 0) (($badRotations | Select-Object -First 4) -join ' ; ')
    Check 'every face #texture key exists in that model''s textures block' ($badTextureRefs.Count -eq 0) (($badTextureRefs | Select-Object -First 4) -join ' ; ')

    # ------------------------------------------------- 11b. author-verbatim geometry (2026-10-03)
    # Vanilla rejects the whole model for any rotation it cannot express (multi-axis Euler, an angle
    # outside +-22.5/+-45, out-of-bounds coordinates) -- strings measured in the 1.21.1 client jar:
    #   Invalid rotation <angle> found, only -45/-22.5/0/22.5/45 allowed
    #   Invalid rotation axis: <axis>
    # Such submissions therefore go into their own geometry file (assets/pifu/geometry/<type>/<id>.json)
    # and are baked into quads by PifuMeshModel (same approach as habitrain_skins' ClawMeshModel). The
    # base model stays a plain vanilla-parseable model -- display/textures/particle and no elements --
    # which is why the strict angle rule above still governs every model vanilla parses.
    $geometryProblems = @()
    $outsideWhitelist = @()
    $geometryCount = 0
    foreach ($path in $geometryFiles.Values) {
        $geometryCount++
        $json = Read-EntryText $path
        if ($null -eq $json) { $geometryProblems += ($path + ' unreadable'); continue }
        try { $obj = $json | ConvertFrom-Json } catch { $geometryProblems += ($path + ' invalid json'); continue }
        if (-not $obj.model) { $geometryProblems += ($path + ' has no "model"') }
        if (-not $obj.textures) { $geometryProblems += ($path + ' has no "textures"') }
        if (-not $obj.elements -or @($obj.elements).Count -eq 0) { $geometryProblems += ($path + ' has no elements') }
        $segments = $path.Split('/')
        $type = $segments[3]
        $id = [System.IO.Path]::GetFileNameWithoutExtension($path)
        # textures: every "texture": "#key" must be declared by this file, and every declared path must
        # really ship a png -- PifuMeshModel silently drops a face whose sprite it cannot resolve, so a
        # dangling reference would show up as an invisible piece of the model rather than an error.
        $geometryKeys = @()
        foreach ($key in [regex]::Matches($json, '"textures"\s*:\s*\{[^}]*\}')) {
            foreach ($k in [regex]::Matches($key.Value, '"([A-Za-z0-9_.\-]+)"\s*:')) { $geometryKeys += $k.Groups[1].Value }
        }
        foreach ($declared in [regex]::Matches($json, '"textures"\s*:\s*\{[^}]*\}')) {
            foreach ($tex in [regex]::Matches($declared.Value, '"([A-Za-z0-9_.\-]+)"\s*:\s*"([a-z0-9_]+):([A-Za-z0-9_./-]+)"')) {
                $ns = $tex.Groups[2].Value
                $texPath = $tex.Groups[3].Value
                if (-not (Entry-Exists ('assets/' + $ns + '/textures/' + $texPath + '.png'))) {
                    $geometryProblems += ($path + ' -> ' + $ns + ':' + $texPath + ' has no png')
                }
            }
        }
        foreach ($ref in [regex]::Matches($json, '"texture"\s*:\s*"#([A-Za-z0-9_.\-]+)"')) {
            if ($geometryKeys -notcontains $ref.Groups[1].Value) {
                $geometryProblems += ($path + ' -> #' + $ref.Groups[1].Value + ' is not declared in its textures')
            }
        }
        # The geometry file names its own base model ("hats:item/<id>" for hats,
        # "starrailexpress:item/skins/<type>/<id>" for weapons). Derive the jar path from that instead of
        # assuming a weapon path: a model id maps to assets/<namespace>/models/<path>.json in every case.
        $modelRef = [string]$obj.model
        if ($modelRef -notmatch ':') {
            $geometryProblems += ($path + ' does not declare its model id')
            continue
        }
        $baseNs = $modelRef.Split(':')[0]
        $basePath = $modelRef.Split(':')[1]
        $base = ('assets/' + $baseNs + '/models/' + $basePath + '.json')
        if (-not (Entry-Exists $base)) {
            $geometryProblems += ($path + ' has no base model ' + $base)
        } else {
            $baseText = Read-EntryText $base
            # Two shapes are valid:
            #   (a) the base keeps every element vanilla CAN parse and the geometry holds only the rest
            #       (owner: never move an author's numbers around more than necessary);
            #   (b) vanilla rejects the whole model (no elements + no parent, or an element it cannot
            #       parse), so the base becomes an empty shell with parent builtin/entity and ALL elements
            #       live in the geometry file -- nothing to draw twice then. 2026-10-08: 5 of Changqing's
            #       submissions baked to the missing model exactly this way.
            $baseHasElements = ($baseText -match '"elements"')
            # the hand-held variant must exist too: the host renders it while the skin is in hand, and the
            # loader reaches it through the _in_hand alias. Same derivation as $base (works for hats too).
            $baseHand = $base.Substring(0, $base.Length - '.json'.Length) + '_in_hand.json'
            # Hats and `back` cosmetics never use an in-hand variant -- the host's SkinClient skips
            # _in_hand for both types, so the in-hand requirement applies only to weapon geometry models.
            $isHatOrBackModel = ($base -like 'assets/hats/models/item/*')
            if (-not $isHatOrBackModel -and -not (Entry-Exists $baseHand)) {
                $geometryProblems += ($path + ' has no _in_hand model (the model in hand would miss its geometry)')
            }
            # the base keeps every element vanilla CAN parse (with the author's metadata) and the geometry
            # file holds only the ones it cannot -- so a legal element in the geometry would draw twice.
            foreach ($element in @($obj.elements)) {
                $rotation = $element.rotation
                $isIllegal = $false
                # MCS knives are driven by our bone renderer (the base only holds the anchor
                # element), so their elements must live in the geometry file or they never draw.
                $isBoneDriven = (Test-BoneDrivenSkin $path)
                # coordinates outside [-16, 32] are rejected by the loader just like a bad rotation
                foreach ($pair in @($element.from, $element.to)) {
                    foreach ($value in @($pair)) {
                        if ([double]$value -lt -16.0 -or [double]$value -gt 32.0) { $isIllegal = $true }
                    }
                }
                if ($null -eq $rotation) {
                    if (-not $isIllegal -and $baseHasElements -and -not $isBoneDriven) { $geometryProblems += ($path + ' has a vanilla-legal element (draws twice)') }
                    continue
                }
                if ($rotation.PSObject.Properties.Name -contains 'angle') {
                    if ($allowedAngles -notcontains [double]$rotation.angle) { $isIllegal = $true }
                } else {
                    # Euler form: only x/y/z are angles. Never enumerate the object's properties -- it also
                    # carries "origin" (an array), and casting that to [double] aborts the whole gate.
                    $active = @()
                    foreach ($axisName in 'x', 'y', 'z') {
                        if ($rotation.PSObject.Properties.Name -contains $axisName) {
                            $axisValue = [double]$rotation.$axisName
                            if ([Math]::Abs($axisValue) -gt 1.0E-6) { $active += $axisValue }
                        }
                    }
                    if ($active.Count -ne 1) { $isIllegal = $true }
                    elseif ($allowedAngles -notcontains [double]$active[0]) { $isIllegal = $true }
                }
                if (-not $isIllegal -and $baseHasElements -and -not $isBoneDriven) { $geometryProblems += ($path + ' has a vanilla-legal element (draws twice)') }
            }
        }
        foreach ($element in @($obj.elements)) {
            if ($null -eq $element.rotation) { continue }
            $rotation = $element.rotation
            # two accepted spellings (PifuGeometry reads both): bbmodel Euler [x,y,z], or the Java model's
            # {"angle": .., "axis": .., "origin": ..} -- the split tool copies whichever the author used.
            if ($rotation.PSObject.Properties.Name -contains 'angle') {
                if ($allowedAngles -notcontains [double]$rotation.angle) { $outsideWhitelist += ($path + ' ' + $rotation.angle) }
            } else {
                # Euler form again: only x/y/z, never "origin" (an array -- casting it aborts the gate).
                foreach ($axisName in 'x', 'y', 'z') {
                    if ($rotation.PSObject.Properties.Name -contains $axisName) {
                        $angle = [double]$rotation.$axisName
                        if ($allowedAngles -notcontains $angle) { $outsideWhitelist += ($path + ' ' + $angle) }
                    }
                }
            }
        }
    }
    Check 'every shipped geometry file is well formed, matches a base model, and holds only elements vanilla cannot parse' ($geometryProblems.Count -eq 0) (($geometryProblems | Select-Object -First 4) -join ' ; ')
    Check 'geometry loader classes are shipped' ((Entry-Exists 'com/pifu/client/model/PifuGeometry.class') -and (Entry-Exists 'com/pifu/client/model/PifuMeshModel.class') -and (Entry-Exists 'com/pifu/client/model/PifuMeshModels.class') -and (Entry-Exists 'com/pifu/client/model/PifuQuadMath.class'))
    # 2026-11-28: hook moved from modifyModelAfterBake to modifyModelOnLoad. afterBake only covers the id
    # being baked right now, while the item "#inventory" variant is a separate BakedModel object -- worn
    # head hats are drawn through it, so wrapping the bare id alone loses the geometry half.
    $pifuMeshModelsClass = Read-EntryLatin1 'com/pifu/client/model/PifuMeshModels.class'
    Check 'the geometry loader only reads our own namespace and only takes over listed model ids' ((Read-EntryLatin1 'com/pifu/client/model/PifuGeometry.class').Contains('geometry') -and (Read-EntryLatin1 'com/pifu/client/model/PifuGeometry.class').Contains('pifu') -and $pifuMeshModelsClass.Contains('PifuGeometry') -and ($pifuMeshModelsClass.Contains('modifyModelOnLoad') -or $pifuMeshModelsClass.Contains('modifyModelAfterBake')))
    # vanilla bakes the _in_hand variant as its own model, and a child model does not carry geometry hung
    # on its parent -- without this alias the shards would be missing from the model held in hand.
    Check 'the geometry loader also takes over the _in_hand variant of a geometry model' ((Read-EntryLatin1 'com/pifu/client/model/PifuMeshModels.class').Contains('_in_hand'))
    if ($geometryCount -gt 0) {
        Write-Host ('    [report] geometry files shipped = ' + $geometryCount + '; rotation values outside the vanilla whitelist = ' + $outsideWhitelist.Count + ' (legal here: PifuMeshModel renders them)')
        foreach ($item in ($outsideWhitelist | Select-Object -First 6)) { Write-Host ('             ' + $item) }
    }

    # ------------------------------------------------- 12. particle texture (the wardrobe's existence test)
    # The host decides "does this skin have a model" with SkinClient.isMissing(BakedModel), which reads
    # BakedModel#getParticleIcon(). Minecraft NEVER returns null there: a model that declares no
    # "particle" texture gets the missingno sprite back, so the wardrobe reports "missing resource" and
    # refuses to equip a model that actually baked and renders fine. Measured in game on 2026-09-28
    # (pifu's own diagnostic): 111/380 available - exactly the models that declared or inherited one.
    # Rule enforced here: every shipped model must declare "particle" itself, or inherit it from a
    # shipped ancestor. Two groups are exempt, and both are excluded from registration anyway:
    #   * the blacklisted root parents (hats:item/hatparent, hatparent2, haticon, simplehats_icon) carry
    #     only a "display" block - they are not hats and have no texture of their own to point at;
    #   * efikt_lei has no textures block and no png at all (PifuSkinRegistrar.EXCLUDED_SKINS).
    $modelHasParticle = @{}
    $modelParent = @{}
    foreach ($name in (Get-EntryNames 'assets/' '.json')) {
        $mm = [regex]::Match($name, '^assets/([a-z0-9_]+)/models/(.+)\.json$')
        if (-not $mm.Success) { continue }
        $ns = $mm.Groups[1].Value
        if ($ns -ne 'hats' -and $ns -ne 'starrailexpress') { continue }
        $id = $ns + ':' + $mm.Groups[2].Value
        $text = Read-EntryText $name
        if ($null -eq $text) { continue }
        $modelHasParticle[$id] = ($text -match '"particle"\s*:')
        $parent = [regex]::Match($text, '"parent"\s*:\s*"([^"]+)"')
        if ($parent.Success) {
            $parentId = $parent.Groups[1].Value
            if ($parentId -notmatch ':') { $parentId = 'minecraft:' + $parentId }
            $modelParent[$id] = $parentId
        }
    }
    $noParticle = @()
    $particleExempt = @(
        'starrailexpress:item/skins/grenade/efikt_lei',
        'hats:item/hatparent', 'hats:item/hatparent2', 'hats:item/haticon', 'hats:item/simplehats_icon'
    )
    foreach ($id in $modelHasParticle.Keys) {
        if ($particleExempt -contains $id) { continue }
        $cur = $id
        $reached = $false
        for ($hop = 0; $hop -lt 10 -and $cur; $hop++) {
            if (-not $modelHasParticle.ContainsKey($cur)) { break }   # left our jar (vanilla / another mod)
            if ($modelHasParticle[$cur]) { $reached = $true; break }
            $cur = if ($modelParent.ContainsKey($cur)) { $modelParent[$cur] } else { $null }
        }
        if (-not $reached) { $noParticle += $id }
    }
    Check 'every model declares or inherits a particle texture (wardrobe availability)' ($noParticle.Count -eq 0) (("missing=" + $noParticle.Count + " ") + (($noParticle | Select-Object -First 4) -join ' ; '))

    # ------------------------------------------------- 13. anchors (head hats vs body/back accessories)
    # HatAnchorHelper reads "hats:anchor" out of the BASE model json itself: "body" attaches the model to
    # the torso (a back accessory; it stops following head rotation), "head" is the implicit default.
    # Only those two values exist, and the authoring spec 3.4 says the in-hand model must not carry the key
    # (the helper never looks there, so a stray key would just mislead the next author).
    $badAnchors = @()
    $inHandAnchors = @()
    $bodyAnchored = @()
    foreach ($name in (Get-EntryNames 'assets/hats/skin_models/' '.json')) {
        $text = Read-EntryText $name
        if ($null -eq $text) { continue }
        $anchorMatch = [regex]::Match($text, '"hats:anchor"\s*:\s*"([A-Za-z_]+)"')
        if (-not $anchorMatch.Success) { continue }
        $anchorValue = $anchorMatch.Groups[1].Value.ToLower()
        if ($anchorValue -ne 'head' -and $anchorValue -ne 'body') { $badAnchors += ($name + ' anchor=' + $anchorValue) }
        if ($name -like '*_in_hand.json') { $inHandAnchors += $name }
        if ($anchorValue -eq 'body') { $bodyAnchored += ($name -replace '.*/', '') }
    }
    Check 'every hats:anchor value is head or body' ($badAnchors.Count -eq 0) ($badAnchors -join ' ; ')
    Check 'no in-hand model declares hats:anchor (only the base model is read)' ($inHandAnchors.Count -eq 0) ($inHandAnchors -join ' ; ')
    Check 'the render path ships the torso-anchor branch (back accessories)' ((Read-EntryLatin1 'com/pifu/client/render/HatRenderLayer.class').Contains('body')) ("body-anchored models: " + ($bodyAnchored -join ', '))
    # Already-published back accessories. Losing one of these anchors would silently put a weapon or a
    # backpack back on the player's head, so they are pinned: adding more is fine, dropping one is not.
    # Convention agreed with the pack owner: a new hat is head-mounted unless the anchor is stated
    # explicitly. 2026-10-08: pifu_pod42 turned out to be a HEAD item (owner) -> it was moved out of the
    # official-back list and its torso anchor removed, so it is no longer pinned here.
    $expectedBodyAnchors = @('backpack', 'crimson_moon_semblance', 'staff_of_homa', 'war_god_blade', 'wolf_gravestone', 'pifu_11_totem', 'pifu_xiaohua_totem')
    $lostAnchors = @()
    foreach ($id in $expectedBodyAnchors) {
        if ($bodyAnchored -notcontains ($id + '.json')) { $lostAnchors += $id }
    }
    Check 'the published back accessories keep their torso anchor (for main mod < 1.1.51)' ($lostAnchors.Count -eq 0) ("anchor lost on: " + ($lostAnchors -join ', '))

    # ------------------------------------------------- 14. 64x64 2D flat skin icons coverage
    $missingIcons = New-Object System.Collections.ArrayList
    $badIconDims = New-Object System.Collections.ArrayList
    $iconCount = 0
    $hatBlacklist = @('hatparent', 'hatparent2', 'simplehats_icon', 'haticon', 'skin_stub')
    $checkIcon64 = {
        param([string]$iconPath, [string]$label)
        if (-not (Entry-Exists $iconPath)) {
            [void]$missingIcons.Add($label)
            return
        }
        $e = $script:entriesRef[$iconPath]
        $stream = $e.Open()
        try {
            $buf = New-Object byte[] 24
            $read = $stream.Read($buf, 0, 24)
            if ($read -lt 24 -or $buf[0] -ne 0x89 -or $buf[1] -ne 0x50 -or $buf[2] -ne 0x4E -or $buf[3] -ne 0x47) {
                [void]$badIconDims.Add($label + ' invalid-png')
                return
            }
            $iw = ([int]$buf[16] -shl 24) -bor ([int]$buf[17] -shl 16) -bor ([int]$buf[18] -shl 8) -bor [int]$buf[19]
            $ih = ([int]$buf[20] -shl 24) -bor ([int]$buf[21] -shl 16) -bor ([int]$buf[22] -shl 8) -bor [int]$buf[23]
            if ($iw -ne 64 -or $ih -ne 64) {
                [void]$badIconDims.Add($label + ' ' + $iw + 'x' + $ih)
            }
        } finally {
            $stream.Dispose()
        }
    }
    foreach ($name in (Get-EntryNames 'assets/hats/skin_models/' '.json')) {
        $id = [System.IO.Path]::GetFileNameWithoutExtension($name)
        if ($hatBlacklist -contains $id) { continue }
        $iconCount++
        & $checkIcon64 ('assets/pifu/textures/gui/skin_icons/hat/' + $id + '.png') ('hat/' + $id)
    }
    foreach ($name in (Get-EntryNames 'assets/hats/models/item/skins/back/' '.json')) {
        $id = [System.IO.Path]::GetFileNameWithoutExtension($name)
        $iconCount++
        & $checkIcon64 ('assets/pifu/textures/gui/skin_icons/back/' + $id + '.png') ('back/' + $id)
    }
    foreach ($wtype in @('knife', 'revolver', 'bat', 'grenade')) {
        foreach ($name in (Get-EntryNames ('assets/starrailexpress/models/item/skins/' + $wtype + '/') '.json')) {
            $id = [System.IO.Path]::GetFileNameWithoutExtension($name)
            if ($id.EndsWith('_in_hand')) { continue }
            if (-not $id.StartsWith('efikt_') -and -not $id.StartsWith('pifu_')) { continue }
            if ($wtype -eq 'grenade' -and $id -eq 'efikt_lei') { continue }
            $iconCount++
            & $checkIcon64 ('assets/pifu/textures/gui/skin_icons/' + $wtype + '/' + $id + '.png') ($wtype + '/' + $id)
        }
    }
    Check ('every registrable skin ships a 64x64 2D flat icon (count=' + $iconCount + ')') ($missingIcons.Count -eq 0 -and $badIconDims.Count -eq 0) (("missing=" + $missingIcons.Count + " bad=" + $badIconDims.Count + " ") + ((@($missingIcons) + @($badIconDims) | Select-Object -First 4) -join ' ; '))
}
finally {
    $zip.Dispose()
}

Write-Host ""
Write-Host ("=== result: " + $script:pass + " passed, " + $script:fail + " failed ===")
if ($script:fail -gt 0) {
    Write-Host "failed checks:" -ForegroundColor Red
    foreach ($n in $script:failedNames) { Write-Host ("  - " + $n) -ForegroundColor Red }
    exit 1
}
exit 0
