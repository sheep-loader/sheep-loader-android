#!/usr/bin/env python3
"""Generate the standalone Sheep API function-table HTML + contract JSON.

Usage: python3 scripts/generate-api-html.py [--out site/sheep-api]
Reads existing repository sources/adapters so the generated reference stays in
sync with the current API version and hook list.
"""
import argparse
import hashlib
import html
import json
import re
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ADAPTER = ROOT / "adapters" / "d27fbd4db0c335be1e3ae532d06f1483984f22a9538c735b2d84f4773b5c496d.json"


def read_api_version():
    """Single source of truth: sheep-core Adapter constants (fall back to root pom version)."""
    adapter_file = ROOT / "sheep-core" / "src" / "main" / "java" / "sheep" / "loader" / "adapter" / "Adapter.java"
    text = adapter_file.read_text(encoding="utf-8")
    for name in ("API_VERSION", "LOADER_VERSION"):
        match = re.search(r'\b' + name + r'\s*=\s*"([^"]+)"', text)
        if match:
            return match.group(1)
    pom = (ROOT / "pom.xml").read_text(encoding="utf-8")
    match = re.search(r"<version>([^<]+)</version>", pom)
    if match:
        return match.group(1)
    raise SystemExit(f"unable to determine API version from {adapter_file} or pom.xml")


API_VERSION = read_api_version()

FEATURE_MATRIX = [
    ("Mod 格式（schemaVersion: 3）", "ok", "ok", "Fabric 风格顶层字段与 custom.sheep；旧 schema: 2 硬切拒绝"),
    ("平台筛选（environment）", "ok", "ok", "\"*\" / \"pc\" / \"android\"；不再按游戏构建版本过滤（适配器仅用于 Hook 选择）"),
    ("数据 Mod / JSON 补丁 / 语言覆盖", "ok", "ok", "共享 sheep-core overlay 与语言合并管线"),
    ("声明式 JSON 规则（custom.sheep.rules）", "ok", "ok", "手机端仅对已接入 Hook 触发的事件生效；cancel 仅部分事件可用"),
    ("Java API 代码 Mod", "ok", "ok", "Android 用 pack-mod 转 DEX jar 后由 InMemoryDexClassLoader 加载；支持 entrypoints.main + 平台键"),
    ("嵌套 JAR（jars）", "ok", "no", "PC 目录 Mod 用相对路径、JAR Mod 提取到 .sheep/cache/nested/<modId>；Android 拒绝嵌套 JAR，需 pack-mod 合并"),
    ("JavaScript 脚本 Mod（custom.sheep.scripts / scriptSandbox）", "ok", "no", "Nashorn / JRE 8，仅桌面 JVM；手机端记录错误并跳过脚本"),
    ("Mixin / ASM 任意字节码注入", "ok", "no", "PC 端 Agent + Mixin；ART 不支持运行时类转换，Android 遇到生效 Mixin 配置会拒绝该 Mod"),
    ("ASM 原生按钮注入（NativeUi.addButton）", "ok", "no", "仅桌面可用；手机端可用共享 Scene2D Ui API"),
    ("Scene2D 自定义 UI（overlay / screen / 设置页）", "ok", "ok", "共享 sheep-api；手机端渲染与输入已纳入长时间实机验证"),
    ("原生 UI 桥接 / Mod Manager 面板", "ok", "ok", "共享 API；手机端原生 View/菜单映射已纳入长时间实机验证"),
    ("可取消事件 .cancel()", "ok", "partial", "PC 核心 Hook 完整接入；手机端 MobileHooks 目前未完整接入可取消包装"),
    ("核心 Hook 覆盖", "ok", "partial", "PC 67 条 / 22 个目标类；Android 固定 33 个 DEX 包装点"),
    ("通用方法 Hook（MethodHooks）", "ok", "ok", "PC 启动时 ASM wrapper；Android 改包时 --hook/--hook-file/索引生成 smali wrapper；共享运行时与 MethodHookBridge"),
    ("原生对象访问 / 存档旁车 / UI 输入拦截 / 地图相机 / 编辑器 / UFMS 预留", "ok", "ok", "共享 sheep-api 源码；MapView 在旧 2024 构建缺少 MapCamera 时安全降级"),
    ("APK 索引与版本差异（index-apk / diff-index）", "no", "ok", "Android patcher 导出 class/method/field 与 Hook 能力，检测游戏更新签名漂移"),
    ("PairIP 停用（仅正版副本 + --i-own-the-game）", "no", "ok", "Android patcher 停用 AoH3 的 PairIP 完整性/许可/原生 VM 入口并清理 Manifest 门禁，保留字符串 vault；需要确认拥有正版"),
    ("overlay 数据热重载 reloadData()", "ok", "ok", "手机端 SheepApi.reloadData() / LoaderContext.reloadData() 可用；DEX 类不支持热重载"),
    ("脚本热重载 reloadScripts()", "ok", "no", "依赖 Nashorn；手机端脚本不可用"),
    ("规则热重载 reloadRules()", "ok", "ok", "共享 RuleEngine，PC/Android 可用"),
    ("内置自测 runSelfTest()", "ok", "ok", "共享 SelfTest 并写 selftest-report.json；已纳入长时间实机验证"),
    ("依赖内置 sheep.api", "ok", "ok", "Android 自动满足 depends.sheep.api（虚拟内置 API）；PC 使用实际 sheep-api.jar"),
    ("PC / Android 实机验收", "ok", "ok", "作者本人与多名受邀测试者长时间实机测试未发现问题（2026-12-28 记录）"),
]


def esc(value):
    return html.escape(str(value), quote=True)


def slug(text):
    s = re.sub(r"[^a-zA-Z0-9]+", "-", str(text)).strip("-").lower()
    return s or "item"


def read_text(path):
    return Path(path).read_text(encoding="utf-8")


# ---------------------------------------------------------------------------
# Source-derived data
# ---------------------------------------------------------------------------

def load_hooks():
    data = json.loads(read_text(ADAPTER))
    hooks = []
    for h in data["hooks"]:
        hooks.append({
            "id": h["id"],
            "class": h["class"],
            "classShort": h["class"].split("/")[-1],
            "method": h["method"],
            "desc": h["desc"],
            "at": h["at"],
            "handler": h.get("handler", ""),
            "required": bool(h.get("required", False)),
        })
    return {
        "adapterId": data.get("adapterId", ""),
        "exeSha256": data.get("exeSha256", ""),
        "classCount": len(data.get("classHashes", {})),
        "hookCount": len(hooks),
        "hooks": hooks,
    }


def load_builds():
    builds = []
    for path in sorted((ROOT / "adapters").glob("*.json")):
        try:
            data = json.loads(read_text(path))
        except Exception:
            continue
        hooks = data.get("hooks", [])
        canonical_hooks = sorted(
            hooks,
            key=lambda h: (h.get("id", ""), h.get("class", ""), h.get("method", ""),
                           h.get("desc", ""), h.get("at", ""), h.get("handler", ""),
                           bool(h.get("required", False))),
        )
        hook_digest = hashlib.sha256(
            json.dumps(canonical_hooks, sort_keys=True, separators=(",", ":")).encode("utf-8")
        ).hexdigest()[:12]
        builds.append({
            "adapterId": data.get("adapterId", path.stem),
            "fileName": path.name,
            "exeSha256": data.get("exeSha256", ""),
            "exeSize": data.get("exeSize", 0),
            "hookCount": len(hooks),
            "classCount": len(data.get("classHashes", {})),
            "hookSignature": hook_digest,
            "requiredHooks": sum(1 for h in hooks if h.get("required")),
            "loaderApi": data.get("loaderApi", API_VERSION),
        })
    return builds


def load_event_types():
    text = read_text(ROOT / "sheep-api/src/main/java/sheep/api/script/ScriptFacade.java")
    pairs = re.findall(r'EVENT_TYPES\.put\("([^"]+)",\s*(\w+)\.class\);', text)
    return [{"key": k, "clazz": c} for k, c in pairs]


EVENT_META = {
    "loaderready": ("Sheep API 初始化完成", False, "both", "游戏窗口创建前，脚本与规则加载后触发"),
    "gameready": ("AA_Game.create() RETURN", False, "both", "游戏窗口与主菜单初始化完成"),
    "frame": ("AA_Game.render() RETURN", False, "both", "每帧主线程触发"),
    "shutdown": ("AA_Game.dispose() ENTRY", False, "both", "游戏关闭时触发"),
    "datechanged": ("Game_Calendar.updateDateNextTurn() RETURN", False, "both", "日期推进后触发"),
    "monthchanged": ("GameThread.updateNewMonth() RETURN", False, "both", "月度更新后触发"),
    "yearchanged": ("GameThread.updateNewYear() RETURN", False, "both", "年度更新后触发"),
    "turnstart": ("Game_Calendar.nextDays RETURN", False, "both", "回合推进后触发"),
    "turnend": ("Game_Calendar.nextDays ENTRY", False, "both", "回合推进前触发"),
    "economyincome": ("Game.getIncomeFromEconomy(I)F RETURN", False, "pc", "可写事件：setIncome()/multiply() 修改收入"),
    "economysettlement": ("settlement.economy.before/after", False, "both", "经济结算事件（civId/kind/gold/income/expenses/manpower）"),
    "financesettlement": ("settlement.finance.before/after", False, "both", "财政结算事件（维护费/贷款/遗产/人力/外交点）"),
    "researchsettlement": ("settlement.research.before/after", False, "both", "科研结算事件（月度科研/进度增量）"),
    "constructionsettlement": ("settlement.construction.before/after", False, "both", "建设结算事件（建筑/奇观进度与剩余时间）"),
    "armyarrival": ("settlement.army.arrival.before/after", False, "both", "军队到达下一省份（armyKey/from/to/civId）"),
    "casualty": ("settlement.casualties.before/after", False, "both", "战斗伤亡/军队被摧毁/战争伤亡统计"),
    "countryeliminated": ("settlement.country.eliminated.before/after", False, "both", "文明被移除及外交清理"),
    "surrender": ("settlement.surrender.before/after", True, "both", "投降结算；before 可 cancel 阻止投降"),
    "victorydefeat": ("settlement.victory_defeat.before/after", False, "both", "游戏结束检查（玩家失败/唯一存活文明/GameLost 画面）"),
    "savegame": ("SaveGameManager.Save_1 before/after", False, "both", "存档前后触发（before 字段区分）"),
    "loadgame": ("Menu_LoadSavedGame.loadAction before/after", False, "both", "读档前后触发（before 字段区分）"),
    "menuopen": ("MenuManager.setViewID / setViewIDWithoutAnimation", False, "both", "原生界面切换时打开"),
    "menuclose": ("MenuManager.setViewID / setViewIDWithoutAnimation", False, "both", "原生界面切换时关闭"),
    "screenopen": ("Ui.screens() 自定义界面激活", False, "partial", "共享 UI 运行时；手机端视界面使用情况而定"),
    "screenclose": ("Ui.screens() 自定义界面退出", False, "partial", "共享 UI 运行时；手机端视界面使用情况而定"),
    "nativescreenchanged": ("MenuManager viewID 变化", False, "partial", "原生 View ID 变化（未映射 screenId=null）"),
    "nativeclick": ("Menu.actionElement(int) ENTRY", True, "pc", "可取消；element() 返回 NativeElement；手机端仅原始 Hook 广播"),
    "nativerightclick": ("Menu.actionElementPPM(int) ENTRY", True, "pc", "可取消；原版右键动作前；手机端暂未包装"),
    "nativehover": ("MenuManager.actionMove ENTRY", False, "pc", "悬停的原版元素变化时触发"),
    "wardeclare": ("DiplomacyManager.declareWar ENTRY", True, "pc", "可取消宣战；字段 attackerCivId/defenderCivId"),
    "wardeclared": ("DiplomacyManager.declareWar RETURN", False, "both", "宣战成功后触发"),
    "peacemade": ("DiplomacyManager.whitePeace RETURN", False, "both", "白和成功后触发（warKey）"),
    "diplomacyaction": ("DiplomacyManager 外交动作", False, "both", "条约/同盟/通行/保证/附庸等动作"),
    "buildingqueue": ("Province.addBuildingConstruction ENTRY", True, "pc", "可取消建造入队；字段 provinceId/building/buildingId"),
    "buildingqueued": ("Province.addBuildingConstruction RETURN", False, "both", "建造入队成功后触发"),
    "buildingcompleted": ("Province.addNewBuilding", False, "both", "建筑完成时触发"),
    "buildingcanceled": ("Province.cancelBuildingConstruction RETURN", False, "pc", "取消建造成功后触发"),
    "buildingdestroyed": ("Province.destroyBuilding RETURN", False, "pc", "建筑拆除后触发"),
    "recruit": ("Civilization.recruitArmy ENTRY", True, "pc", "可取消招兵入队；字段 civId/provinceId/unitId/armyId"),
    "recruitqueued": ("Civilization.recruitArmy RETURN", False, "both", "招兵入队成功后触发"),
    "armymove": ("Civilization.newMove ENTRY", True, "pc", "可取消军队移动指令；字段 civId/fromProvinceId/toProvinceId/armyKey"),
    "armymoveordered": ("Civilization.newMove RETURN", False, "both", "军队移动指令成功后触发"),
    "provinceownerchange": ("Province.setCivID_RemoveOldAddNewToCiv ENTRY", True, "pc", "可取消省份归属变化"),
    "provincecontrollerchanged": ("Province.setOccupiedByCivID ENTRY", False, "pc", "省份控制者变化"),
    "technologyresearched": ("Civilization.setTechnologyResearched RETURN", False, "pc", "科技研究完成"),
    "researchchanged": ("Civilization.setActiveTechResearch RETURN", False, "pc", "当前研究项目变化"),
    "loantaken": ("Civilization.takeLoan RETURN", False, "pc", "成功贷款"),
    "loanrepaid": ("Civilization.repayLoan RETURN", False, "pc", "成功还款"),
    "battlestarted": ("Province.startBattle ENTRY", False, "pc", "战斗开始"),
    "battleended": ("Province.updateArmy_BattleSummary RETURN", False, "pc", "战斗结束（armyKey）"),
    "battlecreated": ("BattleManager.addBattle ENTRY", False, "pc", "战斗对象创建（BattleView）"),
    "battleupdate": ("Battle.updateBattle ENTRY", False, "pc", "每次战斗更新 tick"),
    "siegestatus": ("ProvinceData4.setIsUnderSiege_Just ENTRY", False, "pc", "围城状态变化"),
    "siegeprogress": ("ProvinceData4.setSiegeProgress RETURN", False, "pc", "围城进度变化"),
    "lawadopted": ("LawsManager.adoptReform RETURN", False, "pc", "法案通过"),
    "eventdecision": ("EventsManager.takeEventDecision ENTRY", False, "pc", "事件决策入口"),
    "eventtrigger": ("Event.runTriggers RETURN", False, "pc", "事件条件判定结果"),
    "eventoutcome": ("EventOption.executeOutcome ENTRY", True, "pc", "可取消事件选项结果执行"),
    "aiupdate": ("AI_Manager.updateAll ENTRY", False, "pc", "AI 更新批次开始"),
    "aidecision": ("AI_Manager.update_* 6 个决策步骤 ENTRY", True, "pc", "可取消 AI 决策步骤（civId/decision）"),
    "peacetreaty": ("PeaceTreaty.enforceDemands ENTRY", True, "pc", "可取消和平条约执行（treaty/flag）"),
    "scenarioloaded": ("MapScenarios.loadScenario_64 RETURN", False, "both", "剧本加载完成"),
    "newgamestarted": ("NewGame.initNewGame RETURN", False, "both", "新游戏开始（scenarioTag/playerCivId）"),
    "saveloaded": ("NewGame.initNewGame (读档路径) RETURN", False, "both", "读档完成并初始化（scenarioTag/playerCivId/saveKey）"),
    "gamehook": ("每个核心 Hook 广播", False, "both", "通用 Hook 事件；args 为原始参数副本"),
}


def load_events():
    out = []
    for item in load_event_types():
        meta = EVENT_META.get(item["key"], ("", False, "pc", ""))
        out.append({
            "key": item["key"],
            "clazz": item["clazz"],
            "trigger": meta[0],
            "cancellable": meta[1],
            "platform": meta[2],
            "desc": meta[3],
        })
    return out


SHEEP_API = [
    ("events()", "EventBus", "类型化事件总线：订阅/取消/发送事件", "both", "核心"),
    ("scheduler()", "Scheduler", "主线程调度与延时/重复任务", "both", "核心"),
    ("configDir()", "Path", "sheep.api 自身配置目录", "both", "配置"),
    ("configDir(String modId)", "Path", "按 mod 隔离的配置目录（防路径穿越）", "both", "配置"),
    ("config(String fileName)", "ModConfig", "读取 sheep.api 自身配置", "both", "配置"),
    ("config(String modId, String fileName)", "ModConfig", "读取指定 mod 的独立配置", "both", "配置"),
    ("isMainThread()", "boolean", "当前是否游戏主线程", "both", "核心"),
    ("isDevMode()", "boolean", "是否开发模式（-Dsheep.dev / SHEEP_DEV）", "pc", "调试"),
    ("reloadData()", "boolean", "热重载 overlay 数据/语言/JSON 补丁", "both", "调试"),
    ("reloadScripts()", "boolean", "热重载 JavaScript 脚本与声明式规则", "pc", "调试"),
    ("reloadRules()", "boolean", "仅热重载声明式 JSON 规则", "both", "调试"),
    ("runSelfTest()", "SelfTest.Result", "运行内置自测并写入 .sheep/reports/selftest-report.json", "both", "调试"),
    ("modId()", "String", "当前 API mod id（sheep.api）", "both", "元数据"),
    ("isModLoaded(String modId)", "boolean", "指定 mod 是否已启用加载", "both", "元数据"),
    ("loaderVersion()", "String", "加载器版本", "both", "元数据"),
    ("adapterId()", "String", "当前游戏适配器 ID", "both", "元数据"),
    ("gameRoot()", "Path", "游戏根目录", "both", "元数据"),
    ("sheepHome()", "Path", "sheep-mod 目录", "both", "元数据"),
    ("calendar()", "Calendar", "日历只读访问（turn/day/month/year/hour）", "both", "世界"),
    ("game()", "GameState", "游戏状态查询（主菜单/沙箱/玩家文明等）", "both", "世界"),
    ("playerCivilization()", "Civilization", "玩家文明句柄", "both", "世界"),
    ("civilization(int civId)", "Civilization", "按 ID 获取文明句柄", "both", "世界"),
    ("civilizations()", "List<Civilization>", "全部文明（按帧快照缓存）", "both", "世界"),
    ("province(int provinceId)", "Province", "按 ID 获取省份句柄", "both", "世界"),
    ("provinces()", "List<Province>", "全部省份（按帧快照缓存）", "both", "世界"),
    ("armies()", "List<Army>", "全部军队", "both", "世界"),
    ("armiesOf(int civId)", "List<Army>", "指定文明的所有军队", "both", "世界"),
    ("playerArmies()", "List<Army>", "玩家文明的所有军队", "both", "世界"),
    ("diplomacy(int civId)", "Diplomacy", "文明外交访问", "both", "世界"),
    ("atWar(int civA, int civB)", "boolean", "两个文明是否处于战争", "both", "世界"),
    ("allied(int civA, int civB)", "boolean", "两个文明是否为同盟", "both", "世界"),
    ("economy(int civId)", "Economy", "文明经济访问", "both", "世界"),
    ("actions()", "Actions", "玩法动作 API（全部返回 ActionResult）", "both", "动作"),
    ("hooks()", "Hooks", "原始核心 Hook 订阅（on / onCancellable / onAny）", "both", "Hook"),
    ("methodHooks()", "MethodHooks", "通用方法级 Hook：描述符/稳定 ID、before/after、改参/返回值/跳过原方法、索引与能力查询", "both", "Hook"),
    ("saveData(String modId)", "SaveData", "按存档槽 + mod 隔离的旁车 JSON 数据与存读档事件", "both", "存档"),
    ("refreshWorld()", "void", "使按帧世界缓存失效（批量对象修改后调用）", "both", "世界"),
    ("mapView()", "MapView", "地图坐标/相机/缩放/可见范围与地图绘制 Hook", "both", "UI"),
    ("editor()", "ScenarioEditor", "当前剧本编辑对象读取、自定义页面/入口挂载与编辑器旁车数据", "both", "编辑器"),
    ("ufms()", "Ufms", "UFMS 预留：指令、身份/顺序、时间控制、快照占位与 Provider", "both", "UFMS"),
    ("settlementCatalog()", "List<SettlementCatalog.Entry>", "原生结算 Hook 事件目录（经济/财政/科研/建设/到达/伤亡/灭国/投降/胜负）", "both", "Hook"),
    ("content()", "ContentLookup", "静态内容表查询与类型化包装", "both", "内容"),
    ("ui()", "Ui", "UI 注册表（overlay / screen / 原生桥接 / 设置页）", "both", "UI"),
    ("resources()", "ResourceManager", "classpath / 按 mod / 游戏文件资源读取", "both", "资源"),
    ("mods()", "List<ModInfo>", "已加载 mod 列表（含内置 sheep.api）", "both", "元数据"),
    ("modInfo(String modId)", "ModInfo", "指定 mod 的元数据", "both", "元数据"),
    ("log()", "SheepLogger", "API 日志器", "both", "元数据"),
]

LOADER_API = [
    ("内置 ModInitializer", "onLoad(LoaderContext context)", "void", "代码 mod 入口，游戏窗口创建前调用", "both"),
    ("LoaderContext", "mod(): ModInfo", "ModInfo", "当前 mod 元数据", "both"),
    ("LoaderContext", "logger(): SheepLogger", "SheepLogger", "加载器日志器", "both"),
    ("LoaderContext", "configDir(): Path", "Path", "当前 mod 专属配置目录", "both"),
    ("LoaderContext", "isMainThread(): boolean", "boolean", "当前是否主线程", "both"),
    ("LoaderContext", "readResource(String relativePath): byte[]", "byte[]", "读取当前 mod 内资源（拒绝绝对路径与 ..）", "both"),
    ("LoaderContext", "hasResource(String relativePath): boolean", "boolean", "当前 mod 是否包含资源", "both"),
    ("LoaderContext", "loader(): LoaderInfo", "LoaderInfo", "加载器/适配器元数据", "both"),
    ("LoaderContext", "reloadData(): boolean", "boolean", "重建当前数据 overlay", "both"),
    ("LoaderContext", "isDevMode(): boolean", "boolean", "是否开发模式", "pc"),
    ("LoaderContext", "runOnMainThread(Runnable task)", "void", "在主线程执行任务", "both"),
    ("LoaderContext", "isModLoaded(String id): boolean", "boolean", "指定 mod 是否已加载", "both"),
    ("LoaderContext", "modInfo(String id): ModInfo", "ModInfo", "指定 mod 元数据", "both"),
    ("LoaderContext", "loadedMods(): List<ModInfo>", "List<ModInfo>", "所有已启用 mod", "both"),
    ("LoaderInfo", "loaderVersion() / adapterId() / gameVersion()", "String", "版本与适配器信息", "both"),
    ("LoaderInfo", "gameRoot() / sheepHome()", "Path", "游戏根目录 / sheep-mod 目录", "both"),
    ("ModInfo", "id() / name() / version() / source() / archive()", "混合", "mod 元数据与包位置", "both"),
    ("SheepLogger", "info(String) / warn(String) / error(String[, Throwable])", "void", "写加载器日志", "both"),
    ("EventBus", "on(Class<T> type, Consumer<T> listener): Subscription", "Subscription", "类型化事件订阅（默认同步、优先级 0）", "both"),
    ("EventBus", "on(Class<T> type, int priority, Consumer<T> listener): Subscription", "Subscription", "按优先级订阅（高优先级先执行）", "both"),
    ("EventBus", "on(Class<T> type, Dispatch dispatch, Consumer<T> listener): Subscription", "Subscription", "指定派发线程（如 Dispatch.MAIN_THREAD）", "both"),
    ("EventBus", "on(Class<T> type, int priority, Dispatch dispatch, Consumer<T> listener): Subscription", "Subscription", "完整参数重载", "both"),
    ("EventBus", "post(Object event): void", "void", "发布自定义事件（按运行时类匹配监听器）", "both"),
    ("Scheduler", "runOnMainThread(Runnable task): void", "void", "切回主线程执行", "both"),
    ("Scheduler", "runNow(Runnable task): void", "void", "runOnMainThread 别名", "both"),
    ("Scheduler", "submit(Callable<T> task): Future<T>", "Future<T>", "主线程执行并返回 Future", "both"),
    ("Scheduler", "callOnMainThread(Callable<T> task): Future<T>", "Future<T>", "submit 别名", "both"),
    ("Scheduler", "runLater(long delayFrames, Runnable task): Cancellable", "Cancellable", "延迟 N 帧后执行一次", "both"),
    ("Scheduler", "repeat(long initialDelayFrames, long intervalFrames, Runnable task): Cancellable", "Cancellable", "每 N 帧重复执行", "both"),
    ("Scheduler", "runLaterSeconds(double delaySeconds, Runnable task): Cancellable", "Cancellable", "按渲染时间延迟执行", "both"),
    ("Scheduler", "repeatSeconds(double initialDelaySeconds, double intervalSeconds, Runnable task): Cancellable", "Cancellable", "按渲染时间重复执行", "both"),
    ("Scheduler", "clear(): void / frame(): long", "void / long", "清空任务 / 当前调度帧号", "both"),
    ("Hooks", "on(String hook, HookListener listener): Subscription", "Subscription", "订阅原始 Hook 通知（参数副本）", "both"),
    ("Hooks", "onCancellable(String hook, CancellableHookListener listener): Subscription", "Subscription", "订阅可取消 Hook，返回 true 阻止游戏动作", "both"),
    ("Hooks", "onAny(HookListener listener): Subscription", "Subscription", "观察所有核心 Hook 广播", "both"),
    ("ModConfig", "load(Path configDir, String fileName) / load(Path file)", "ModConfig", "加载 JSON 配置，损坏时回退默认值", "both"),
    ("ModConfig", "getString/getInt/getLong/getDouble/getBoolean(String key, T fallback)", "混合", "读取带默认值的配置项", "both"),
    ("ModConfig", "set(String key, Object value): ModConfig", "ModConfig", "设置配置项（链式调用）", "both"),
    ("ModConfig", "save(): ModConfig / trySave(): boolean", "ModConfig / boolean", "保存配置；save 失败抛出异常，trySave 返回 false", "both"),
    ("ModConfig", "file(): Path / data(): Map<String,Object>", "Path / Map", "配置文件路径 / 原始数据", "both"),
    ("ResourceManager", "readModBytes(String modId, String path): byte[]", "byte[]", "按 mod 隔离读取资源字节", "both"),
    ("ResourceManager", "readModUtf8(String modId, String path): String", "String", "按 mod 隔离读取 UTF-8 文本", "both"),
    ("ResourceManager", "modResourceExists(String modId, String path): boolean", "boolean", "按 mod 判断资源是否存在", "both"),
    ("ResourceManager", "readClasspathBytes/Utf8(String path)", "混合", "读取共享 classpath 资源（旧接口）", "both"),
    ("ResourceManager", "readGameBytes/Utf8(String path): gameFileExists(String path)", "混合", "通过覆盖层感知的 Gdx.files 读取游戏文件", "both"),
    ("ActionResult", "ok() / isSuccess() / action() / reason() / error() / toString()", "混合", "动作执行结果与失败原因", "both"),
    ("MethodHooks", "on/before/after/onIfAvailable(selector, hook) / registerMethod / registerAlias / loadIndexJson/File / query/methods/diagnostics", "HookRegistration / MethodInfo", "通用方法 Hook 注册、索引、能力查询与诊断", "both"),
    ("MethodHookContext", "arg(i)/setArg(i,v) / args() / self() / returnValue()/setReturnValue(v) / skipOriginal()/skipWith(v)", "混合", "Hook 调用上下文（按描述符自动类型转换）", "both"),
    ("GameObject / GameObjects", "of / raw / get/getSafe/set/trySet / call/callSafe / query/find / civilizations/provinces/armies", "GameObject / List", "任意原生游戏对象读写、遍历与查询", "both"),
    ("GameTasks", "runOnMainThread / submit / callOnMainThread / runLaterSeconds / repeatSeconds", "Future / Cancellable", "主线程任务与延迟/重复执行", "both"),
    ("SaveData / SaveDataStore", "get/set/remove/snapshot / flush/tryFlush / reload / deleteCurrentSlot / onSaveFailed", "SaveData / void", "按存档槽 + mod 隔离的旁车数据与生命周期", "both"),
    ("SaveDataEvent", "stage() / modId() / slotKey() / error() / isSaveFailure()", "混合", "BEFORE_SAVE/SAVE_SUCCESS/SAVE_FAILURE/LOAD_COMPLETE", "both"),
    ("UiInput", "register(priority, interceptor) / clear()", "Registration", "Stage 与原版输入之前的原始输入拦截", "both"),
    ("MapView", "screenToView/mapToScreen/provinceCenterToScreen / cameraAngle/Matrix / zoom/setZoom / visibleViewBounds / onDrawBefore/After", "float/boolean/HookRegistration", "地图坐标、相机、缩放与绘制 Hook", "both"),
    ("ScenarioEditor / EditorData", "isEditingScenario/scenario/details/scenarioTag / addPage/openPage/addEntry / data / save/copyTo/exportTo/importFrom", "混合", "剧本编辑器读取、自定义页面/入口与旁车数据", "both"),
    ("Ufms", "commands() / identity() / time() / snapshots() / setProvider(provider)", "UfmsCommands / UfmsIdentity / UfmsTime / UfmsSnapshots", "UFMS 预留：指令、身份/顺序、时间与快照接口", "both"),
    ("UfmsProvider", "participants / pause/resume/setSpeed/advanceDays/advanceTurns / supportsSnapshotRestore/restoreSnapshot", "混合", "未来 UFMS 传输/会话层接入点", "both"),
    ("SettlementCatalog", "all() / byId(id) / byCategory(category)", "Entry", "原生结算 Hook 目录（30 个方法入口、事件类型、Hook 名、是否可取消）", "both"),
    ("SettlementHooks", "register() / registeredCount() / resetForTests()", "int / void", "注册原生结算目录到 MethodHooks 并转发类型化事件", "both"),
]

ACTION_META = {
    "setGameSpeed": ("时间", "设置游戏速度（自动限制在允许范围）"),
    "pauseGame": ("时间", "暂停游戏"),
    "resumeGame": ("时间", "恢复游戏"),
    "advanceDays": ("时间", "推进指定天数"),
    "addGold": ("经济/省份", "增加文明金币"),
    "setGold": ("经济/省份", "设置文明金币"),
    "addManpower": ("经济/省份", "增加文明人力"),
    "setTaxEfficiency": ("经济/省份", "设置省份税收效率"),
    "setDevastation": ("经济/省份", "设置省份破坏度"),
    "setLoot": ("经济/省份", "设置省份掠夺值"),
    "addBuildingConstruction": ("经济/省份", "把建筑加入省份建造队列"),
    "cancelBuildingConstruction": ("经济/省份", "取消省份建筑建造"),
    "completeBuilding": ("经济/省份", "直接完成省份建筑"),
    "destroyBuilding": ("经济/省份", "拆除省份建筑"),
    "setProvinceOwner": ("经济/省份", "设置省份归属文明"),
    "setProvinceController": ("经济/省份", "设置省份实际控制文明"),
    "setWasteland": ("经济/省份", "设置省份荒地等级"),
    "declareWar": ("外交", "对目标文明宣战"),
    "makePeace": ("外交", "按战争 key 达成和平"),
    "addAlliance": ("外交", "建立同盟"),
    "removeAlliance": ("外交", "解除同盟"),
    "addTruce": ("外交", "签订停战协议"),
    "removeTruce": ("外交", "解除停战协议"),
    "addNonAggressionPact": ("外交", "签订互不侵犯条约"),
    "removeNonAggressionPact": ("外交", "解除互不侵犯条约"),
    "addMilitaryAccess": ("外交", "授予军事通行权"),
    "removeMilitaryAccess": ("外交", "撤销军事通行权"),
    "addGuarantee": ("外交", "保证目标文明独立"),
    "removeGuarantee": ("外交", "撤销独立保证"),
    "addVassal": ("外交", "使目标文明成为附庸"),
    "removeVassal": ("外交", "解除附庸关系"),
    "setRelation": ("外交", "设置两文明关系值"),
    "setVassalTributeLevel": ("外交", "设置附庸贡赋等级"),
    "setVassalManpowerLevel": ("外交", "设置附庸人力贡献等级"),
    "setVassalCanDeclareWar": ("外交", "设置附庸是否可以自主宣战"),
    "recruitArmy": ("军事", "在省份招募军队"),
    "moveArmy": ("军事", "移动军队到目标省份"),
    "disbandArmy": ("军事", "解散指定军队"),
    "cancelAllRecruits": ("军事", "取消文明所有招募队列"),
    "moveCapital": ("军事", "迁都到指定省份"),
    "setGovernmentId": ("内政/科技/贷款", "设置文明政体"),
    "setStabilityLost": ("内政/科技/贷款", "设置文明稳定度损失"),
    "setActiveResearch": ("内政/科技/贷款", "设置当前研究科技"),
    "takeLoan": ("内政/科技/贷款", "向银行贷款"),
    "repayLoan": ("内政/科技/贷款", "偿还指定贷款"),
    "setWarWeariness": ("内政/科技/贷款", "设置文明厌战度"),
}


def load_actions():
    text = read_text(ROOT / "sheep-api/src/main/java/sheep/api/action/Actions.java")
    out = []
    for m in re.finditer(r"public ActionResult (\w+)\(([^)]*)\)", text):
        name, params = m.group(1), m.group(2).strip()
        params = re.sub(r"\s+", " ", params)
        cat, desc = ACTION_META.get(name, ("其他", ""))
        out.append({
            "name": name,
            "category": cat,
            "signature": f"{name}({params})",
            "params": params,
            "returns": "ActionResult",
            "desc": desc,
            "platform": "both",
        })
    return out


RULE_FIELDS = [
    ("id", "规则名（日志用）", "string", "必填"),
    ("on", "事件名（与事件表 key 相同，不区分大小写）", "string", "必填"),
    ("when", "事件字段条件；所有字段都需匹配", "object", "可选"),
    ("chance", "触发概率 0–1", "number", "可选，默认 1.0"),
    ("cancel", "true 时取消实现 Cancellable 的事件（阻止原版动作）", "boolean", "可选"),
    ("do", "按顺序执行的动作数组", "array", "必填/可为空"),
]

RULE_OPS = [
    ("eq", "等于", '{"civId": {"eq": 5}}'),
    ("ne", "不等于", '{"decision": {"ne": "move_units"}}'),
    ("gt / gte", "大于 / 大于等于", '{"turn": {"gte": 10}}'),
    ("lt / lte", "小于 / 小于等于", '{"turn": {"lt": 50}}'),
    ("contains", "字符串包含或列表包含", '{"decision": {"contains": "recruit"}}'),
    ("in", "实际值在数组中", '{"civId": {"in": [1, 2, 3]}}'),
    ("truthy", "真值判断（布尔/非零/非空字符串）", '{"passed": {"truthy": true}}'),
]

RULE_ACTIONS = [
    ("log", "message", "写 info 日志，支持 {event.<getter>} 占位"),
    ("warn", "message", "写 warn 日志"),
    ("toast", "message", "游戏内 Toast 提示"),
    ("addGold", "civ, amount", "增加金币"),
    ("setGold", "civ, amount", "设置金币"),
    ("addManpower", "civ, amount", "增加人力"),
    ("setTaxEfficiency", "province, value", "设置省份税收效率"),
    ("setDevastation", "province, value", "设置省份破坏度"),
    ("setLoot", "province, value", "设置省份掠夺值"),
    ("addBuildingConstruction", "province, building, buildingId", "建筑入队"),
    ("declareWar", "attacker, defender", "宣战"),
    ("makePeace", "warKey", "议和"),
    ("addAlliance", "civA, civB", "建立同盟"),
    ("removeAlliance", "civA, civB", "解除同盟"),
    ("addTruce", "civA, civB", "签订停战"),
    ("removeTruce", "civA, civB", "解除停战"),
    ("addNonAggressionPact", "civA, civB", "互不侵犯"),
    ("addMilitaryAccess", "civA, civB", "军事通行"),
    ("addGuarantee", "civA, civB", "保证独立"),
    ("addVassal", "lord, vassal", "建立附庸"),
    ("setRelation", "civA, civB, value", "设置关系"),
    ("setActiveResearch", "civ, tech", "设置当前研究"),
    ("takeLoan", "civ", "贷款"),
    ("repayLoan", "civ, index", "还款"),
    ("setWarWeariness", "civ, value", "设置厌战度"),
    ("setGameSpeed", "value", "设置游戏速度"),
    ("advanceDays", "days", "推进天数"),
    ("pauseGame", "—", "暂停"),
    ("resumeGame", "—", "恢复"),
]

CONTENT_TYPES = [
    ("Civilization", "文明句柄：经济、外交、科技、贷款、省份与军队访问", "sheep-api/src/main/java/sheep/api/game/Civilization.java"),
    ("Province", "省份句柄：归属、控制、建设、围城、数据层与修改方法", "sheep-api/src/main/java/sheep/api/game/Province.java"),
    ("Army", "军队句柄：按文明/玩家/省份查询与状态读取", "sheep-api/src/main/java/sheep/api/game/Army.java"),
    ("Diplomacy", "外交访问：战争、同盟、停战、通行、保证、附庸、宿敌等", "sheep-api/src/main/java/sheep/api/game/Diplomacy.java"),
    ("Economy", "经济访问：收入、支出、结余、国库、贷款", "sheep-api/src/main/java/sheep/api/game/Economy.java"),
    ("Calendar", "日历只读访问：回合、日期、小时、游戏速度", "sheep-api/src/main/java/sheep/api/game/Calendar.java"),
    ("GameState", "全局状态：主菜单/游戏内、沙箱、观战、战争迷雾、玩家文明", "sheep-api/src/main/java/sheep/api/game/GameState.java"),
    ("ContentLookup", "静态内容表查询与按 id/tag 的类型化包装", "sheep-api/src/main/java/sheep/api/game/ContentLookup.java"),
    ("ResourceManager", "按 mod 隔离资源、classpath 资源与游戏文件读取", "sheep-api/src/main/java/sheep/api/resource/ResourceManager.java"),
]

UI_API = [
    ("Ui", "addOverlay(String id, UiLayer layer, UiOverlay overlay)", "void", "注册自定义 HUD/窗口/模态层 overlay", "both"),
    ("Ui", "removeOverlay(String id) / hasOverlay(String id) / overlayIds()", "混合", "移除/判断/列出 overlay", "both"),
    ("Ui", "theme() / kit() / screens() / currentScreen() / context()", "混合", "主题、控件工厂、整屏替换、上下文", "both"),
    ("Ui", "toast(String message[, int durationFrames])", "void", "自动消失提示条", "both"),
    ("Ui", "keybindings() / menuButtons() / settings()", "混合", "快捷键、主菜单按钮、Mod 设置页", "both"),
    ("Ui", "openModManager() / closeModManager() / isModManagerOpen()", "混合", "内置 Mod 管理器（F10）", "both"),
    ("UiKit", "label/mutedLabel/title/button/textField/checkBox/progressBar/slider/selectBox/scrollPane/window/panel/column", "混合", "Scene2D 控件工厂（1920×1080 逻辑视口）", "both"),
    ("UiKit", "showModalDialog / showConfirmDialog / showInputDialog", "String", "对话框，返回 overlay id", "both"),
    ("NativeUi", "currentScreen() / activeMenus() / topMenu() / allElements()", "混合", "读取原版菜单与元素", "both"),
    ("NativeUi", "enqueue(Runnable mutation) / queuedMutations()", "混合", "帧边界安全修改队列", "both"),
    ("NativeUi", "addButton(ScreenId, id, label, x, y, w, h, onClick) / removeButton(id)", "Registration", "持久注入原生按钮（ASM 生成 Button 子类）", "pc"),
    ("NativeMenu", "unwrap/isVisible/setVisible/size/element/elements/set/add/remove/clear", "混合", "原版菜单操作（建议通过 NativeUi.enqueue）", "both"),
    ("NativeElement", "wrap/type/x/y/width/height/setPosition/setSize/visible/clickable/text/setText/click/rightClick/rawField/setRawField", "混合", "原版 UI 元素读取与修改", "both"),
    ("ScriptRuntime", 'mod.json: custom.sheep.scripts = ["scripts/main.js"], scriptSandbox: true', "—", "JavaScript 脚本 mod（Nashorn，PC JVM；手机端不支持）", "pc"),
]

MOBILE_HOOKS = [
    ("core.create", "AA_Game", "create", "()V", "CREATE", "onGameCreate", "是"),
    ("core.files", "FileManager", "loadFile", "(Ljava/lang/String;)Lcom/badlogic/gdx/files/FileHandle;", "FILE_OVERLAY", "resolveFile", "是"),
    ("core.android_launcher", "AndroidLauncher", "onCreate", "(Landroid/os/Bundle;)V", "LAUNCHER_CREATED", "onLauncherCreated", "否"),
    ("event.frame", "AA_Game", "render", "()V", "AFTER_NOARG", "onFrame", "否"),
    ("event.shutdown", "AA_Game", "dispose", "()V", "ENTRY_NOARG", "onDispose", "否"),
    ("event.date", "Game_Calendar", "updateDateNextTurn", "()V", "AFTER_NOARG", "onDateChanged", "否"),
    ("event.month", "GameThread", "updateNewMonth", "()V", "AFTER_NOARG", "onMonthChanged", "否"),
    ("event.year", "GameThread", "updateNewYear", "()V", "AFTER_NOARG", "onYearChanged", "否"),
    ("event.turn", "Game_Calendar", "nextDays", "(I)V", "TURN", "onTurnBefore, onTurnAfter", "否"),
    ("event.save", "SaveGameManager", "Save_1", "()V", "SAVE", "onSaveBefore, onSaveAfter", "否"),
    ("event.load", "Menu_LoadSavedGame", "loadAction", "()V", "LOAD_ACTION", "onLoadBefore", "否"),
    ("event.scenario", "MapScenarios", "loadScenario_64", "()V", "AFTER_NOARG", "onScenarioLoaded", "否"),
    ("event.newgame", "NewGame", "initNewGame", "()V", "AFTER_NOARG", "onGameInitialized", "否"),
    ("event.menu.view1", "MenuManager", "setViewID", "(Laoc/kingdoms/lukasz/menu/View;)V", "AFTER_THIS", "onMenuViewChanged", "否"),
    ("event.menu.view2", "MenuManager", "setViewIDWithoutAnimation", "(Laoc/kingdoms/lukasz/menu/View;)V", "AFTER_THIS", "onMenuViewChanged", "否"),
    ("event.menu.click", "Menu", "actionElement", "(I)V", "ENTRY_THIS_INT", "onMenuElementAction", "否"),
    ("event.war", "DiplomacyManager", "declareWar", "(IIZLjava/util/List;Z)Z", "WAR_RESULT", "onDeclareWarResult", "否"),
    ("event.peace", "DiplomacyManager", "whitePeace", "(Ljava/lang/String;)Z", "PEACE_RESULT", "onPeaceResult", "否"),
    ("event.diplomacy.addAlliance", "DiplomacyManager", "addAlliance", "(II)V", "DIPLOMACY_VOID", "onDiplomacyAction (alliance.add)", "否"),
    ("event.diplomacy.removeAlliance", "DiplomacyManager", "removeAlliance", "(II)V", "DIPLOMACY_VOID", "onDiplomacyAction (alliance.remove)", "否"),
    ("event.diplomacy.addTruce", "DiplomacyManager", "addTruce", "(II)V", "DIPLOMACY_VOID", "onDiplomacyAction (truce.add)", "否"),
    ("event.diplomacy.removeTruce", "DiplomacyManager", "removeTruce", "(II)V", "DIPLOMACY_VOID", "onDiplomacyAction (truce.remove)", "否"),
    ("event.diplomacy.addNonAggressionPact", "DiplomacyManager", "addNonAggressionPact", "(II)V", "DIPLOMACY_VOID", "onDiplomacyAction (non_aggression.add)", "否"),
    ("event.diplomacy.removeNonAggressionPact", "DiplomacyManager", "removeNonAggressionPact", "(II)V", "DIPLOMACY_VOID", "onDiplomacyAction (non_aggression.remove)", "否"),
    ("event.diplomacy.removeMilitaryAccess", "DiplomacyManager", "removeMilitaryAccess", "(II)V", "DIPLOMACY_VOID", "onDiplomacyAction (military_access.remove)", "否"),
    ("event.diplomacy.addGuarantee", "DiplomacyManager", "addGuarantee", "(II)V", "DIPLOMACY_VOID", "onDiplomacyAction (guarantee.add)", "否"),
    ("event.diplomacy.removeGuarantee", "DiplomacyManager", "removeGuarantee", "(II)V", "DIPLOMACY_VOID", "onDiplomacyAction (guarantee.remove)", "否"),
    ("event.diplomacy.addVassal", "DiplomacyManager", "addVassal", "(II)V", "DIPLOMACY_VOID", "onDiplomacyAction (vassal.add)", "否"),
    ("event.diplomacy.addMilitaryAccess", "DiplomacyManager", "addMilitaryAccess", "(II)Z", "ACCESS_RESULT", "onDiplomacyAccessResult", "否"),
    ("event.building.queue", "Province", "addBuildingConstruction", "(II)Z", "BUILDING_QUEUED", "onBuildingQueuedResult", "否"),
    ("event.building.complete", "Province", "addNewBuilding", "(Laoc/kingdoms/lukasz/map/province/ProvinceConstructedBuilding;)V", "ENTRY_THIS_ARG0", "onBuildingCompleted", "否"),
    ("event.recruit", "Civilization", "recruitArmy", "(Laoc/kingdoms/lukasz/map/army/ArmyRecruit;)Z", "RECRUIT_QUEUED", "onRecruitQueuedResult", "否"),
    ("event.army", "Civilization", "newMove", "(IILjava/lang/String;IZ)Z", "ARMY_MOVE", "onArmyMoveOrderedResult", "否"),
]


def load_type_methods():
    types = []
    for name, desc, rel in CONTENT_TYPES:
        path = ROOT / rel
        methods = []
        if path.is_file():
            for line in read_text(path).splitlines():
                if "=" in line.split("(", 1)[0]:
                    continue
                m = re.match(r"\s*public\s+(?:static\s+)?(?:final\s+)?(.+?)\s+(\w+)\s*\(([^)]*)\)", line)
                if not m:
                    continue
                ret, mname, params = m.group(1).strip(), m.group(2), m.group(3).strip()
                if not mname or not mname[0].islower():
                    continue
                if mname in ("class", "interface") or ret in ("class", "interface", "new"):
                    continue
                params = re.sub(r"\s+", " ", params)
                methods.append({"sig": f"{mname}({params})", "ret": ret})
        # de-duplicate signatures keeping order
        seen = set()
        uniq = []
        for m in methods:
            if m["sig"] not in seen:
                seen.add(m["sig"])
                uniq.append(m)
        types.append({"name": name, "desc": desc, "methods": uniq})
    return types


# ---------------------------------------------------------------------------
# HTML rendering helpers
# ---------------------------------------------------------------------------

def platform_badge(platform):
    if platform == "both":
        return '<span class="badge both">PC · Android</span>'
    if platform == "pc":
        return '<span class="badge pc">PC</span>'
    if platform == "partial":
        return '<span class="badge partial">PC · Android*</span>'
    if platform == "android":
        return '<span class="badge android">Android</span>'
    return esc(platform)


def render_table(headers, rows, empty_text="没有匹配项"):
    """rows: list of dicts with cells (list of html), platform, search."""
    out = ['<div class="table-wrap"><table><thead><tr>']
    for h in headers:
        out.append(f"<th>{esc(h)}</th>")
    out.append("</tr></thead><tbody>")
    for r in rows:
        plat = r.get("platform", "both")
        search = (r.get("search") or " ".join(re.sub(r"<[^>]+>", " ", c) for c in r["cells"])).lower()
        out.append(
            f'<tr data-filter-item data-platform="{esc(plat)}" data-search="{esc(search)}">'
        )
        for c in r["cells"]:
            out.append(f"<td>{c}</td>")
        out.append("</tr>")
    out.append("</tbody></table></div>")
    return "".join(out)


def code(text):
    return f"<code>{esc(text)}</code>"


def inline_code(text):
    escaped = esc(text)
    return re.sub(r"`([^`]+)`", lambda m: f"<code>{m.group(1)}</code>", escaped)


def build_html(data):
    hooks = data["hooks"]
    events = data["events"]
    actions = data["actions"]
    sheepapi = data["sheepapi"]
    loader = data["loader"]
    types = data["types"]
    mobile_hooks = data["mobile"]["hookSpecs"]

    # ---------------- SheepApi table ----------------
    rows = []
    for x in sheepapi:
        rows.append({
            "platform": x["platform"],
            "search": f"{x['sig']} {x['returns']} {x['desc']} {x['category']}",
            "cells": [
                f"<span class='cat-tag'>{esc(x['category'])}</span>",
                f"<code class='sig'>SheepApi.{esc(x['sig'])}</code>",
                f"<span class='ret'>{esc(x['returns'])}</span>",
                esc(x["desc"]),
                platform_badge(x["platform"]),
            ],
        })
    sheepapi_table = render_table(["分类", "函数", "返回", "说明", "平台"], rows)

    # ---------------- Loader table ----------------
    rows = []
    for x in loader:
        rows.append({
            "platform": x["platform"],
            "search": f"{x['category']} {x['sig']} {x['returns']} {x['desc']}",
            "cells": [
                f"<span class='cat-tag'>{esc(x['category'])}</span>",
                f"<code class='sig'>{esc(x['sig'])}</code>",
                f"<span class='ret'>{esc(x['returns'])}</span>",
                esc(x["desc"]),
                platform_badge(x["platform"]),
            ],
        })
    loader_table = render_table(["接口/类", "函数签名", "返回", "说明", "平台"], rows)

    # ---------------- Actions table ----------------
    rows = []
    for a in actions:
        rows.append({
            "platform": a["platform"],
            "search": f"{a['name']} {a['category']} {a['signature']} {a['desc']}",
            "cells": [
                f"<span class='cat-tag'>{esc(a['category'])}</span>",
                f"<code class='sig'>actions().{esc(a['signature'])}</code>",
                esc(a["desc"]),
                platform_badge(a["platform"]),
            ],
        })
    actions_table = render_table(["分类", "方法（SheepApi.actions()）", "说明", "平台"], rows)

    # ---------------- Events table ----------------
    rows = []
    for e in events:
        cancel = '<span class="badge cancel">可取消</span>' if e["cancellable"] else '<span class="muted">—</span>'
        rows.append({
            "platform": e["platform"],
            "search": f"{e['key']} {e['clazz']} {e['trigger']} {e['desc']} {'cancellable' if e['cancellable'] else ''}",
            "cells": [
                f"<code class='sig'>{esc(e['key'])}</code>",
                f"<code>{esc(e['clazz'])}</code>",
                f"<span class='trigger'>{esc(e['trigger'])}</span>",
                cancel,
                platform_badge(e["platform"]),
                esc(e["desc"]),
            ],
        })
    events_table = render_table(["事件名 (script/rules)", "Java 类", "触发方式 / 游戏方法", "可取消", "平台", "说明"], rows)

    # ---------------- Rules tables ----------------
    rows = []
    for name, desc, typ, req in RULE_FIELDS:
        rows.append({
            "platform": "both",
            "search": f"rule field {name} {desc} {typ} {req}",
            "cells": [f"<code class='sig'>{esc(name)}</code>", esc(desc), f"<span class='ret'>{esc(typ)}</span>", esc(req)],
        })
    rule_fields_table = render_table(["规则字段", "说明", "类型", "约束"], rows)

    rows = []
    for op, desc, example in RULE_OPS:
        rows.append({
            "platform": "both",
            "search": f"condition operator {op} {desc} {example}",
            "cells": [f"<code class='sig'>{esc(op)}</code>", esc(desc), f"<code>{esc(example)}</code>"],
        })
    rule_ops_table = render_table(["操作符", "含义", "示例"], rows)

    rows = []
    for name, params, desc in RULE_ACTIONS:
        rows.append({
            "platform": "both",
            "search": f"rule action {name} {params} {desc}",
            "cells": [f"<code class='sig'>{esc(name)}</code>", f"<span class='ret'>{esc(params)}</span>", esc(desc), platform_badge("both")],
        })
    rule_actions_table = render_table(["动作 action", "参数", "说明", "平台"], rows)

    # ---------------- World / content cards ----------------
    type_cards = []
    for t in types:
        chips = "".join(f"<code class='method-chip'>{esc(m['sig'])}</code>" for m in t["methods"])
        search = (t["name"] + " " + t["desc"] + " " + " ".join(m["sig"] for m in t["methods"])).lower()
        type_cards.append(
            f'<article class="type-card" data-filter-item data-platform="both" data-search="{esc(search)}">'
            f'<div class="type-head"><h3>{esc(t["name"])}</h3><span class="badge both">PC · Android</span></div>'
            f'<p>{esc(t["desc"])}</p>'
            f'<div class="method-list">{chips}</div>'
            f'<div class="type-foot">{len(t["methods"])} 个公开方法</div></article>'
        )
    type_cards_html = "".join(type_cards)

    # ---------------- UI table ----------------
    rows = []
    for x in data["ui"]:
        rows.append({
            "platform": x["platform"],
            "search": f"{x['iface']} {x['sig']} {x['returns']} {x['desc']}",
            "cells": [
                f"<span class='cat-tag'>{esc(x['iface'])}</span>",
                f"<code class='sig'>{esc(x['sig'])}</code>",
                f"<span class='ret'>{esc(x['returns'])}</span>",
                esc(x["desc"]),
                platform_badge(x["platform"]),
            ],
        })
    ui_table = render_table(["接口", "函数 / 用法", "返回", "说明", "平台"], rows)

    # ---------------- Hooks table ----------------
    rows = []
    for h in hooks:
        rows.append({
            "platform": "pc",
            "search": f"{h['id']} {h['class']} {h['classShort']} {h['method']} {h['desc']} {h['at']} {h['handler']}",
            "cells": [
                f"<code class='sig'>{esc(h['id'])}</code>",
                f"<span title='{esc(h['class'])}'>{esc(h['classShort'])}</span>",
                f"<code>{esc(h['method'])}</code>",
                f"<code class='desc-code'>{esc(h['desc'])}</code>",
                f"<span class='cat-tag'>{esc(h['at'])}</span>",
                f"<code>{esc(h['handler'])}</code>",
                '<span class="badge req">必需</span>' if h["required"] else '<span class="muted">可选</span>',
            ],
        })
    hooks_table = render_table(["Hook ID", "目标类", "方法", "描述符", "注入点", "回调", "必需"], rows)

    # ---------------- Mobile hooks table ----------------
    rows = []
    for x in mobile_hooks:
        rows.append({
            "platform": "android",
            "search": f"{x['id']} {x['owner']} {x['method']} {x['desc']} {x['kind']} {x['handler']}",
            "cells": [
                f"<code class='sig'>{esc(x['id'])}</code>",
                f"<span>{esc(x['owner'])}</span>",
                f"<code>{esc(x['method'])}</code>",
                f"<code class='desc-code'>{esc(x['desc'])}</code>",
                f"<span class='cat-tag'>{esc(x['kind'])}</span>",
                f"<code>{esc(x['handler'])}</code>",
                '<span class="badge req">必需</span>' if x["required"] == "是" else '<span class="muted">可选</span>',
            ],
        })
    mobile_hooks_table = render_table(["Hook ID", "目标类", "方法", "描述符", "包装类型", "回调 MobileHooks", "必需"], rows)

    # ---------------- Quickstart snippets ----------------
    java_snippet = '''public final class MyMod implements ModInitializer {
    @Override
    public void onLoad(LoaderContext ctx) {
        ctx.logger().info("Hello from " + ctx.mod().id());
        SheepApi.events().on(GameStartedEvent.class, e -> {
            SheepApi.actions().addGold(SheepApi.game().playerCivId(), 100f);
        });
        SheepApi.events().on(TurnStartEvent.class, e -> {
            SheepApi.ui().toast("Turn " + e.turn());
        });
    }
}'''
    rule_snippet = '''{
  "rules": [
    {
      "id": "reward-player",
      "on": "turnStart",
      "when": { "turn": { "gte": 10 } },
      "do": [
        { "action": "log", "message": "turn {event.turn}" },
        { "action": "addGold", "civ": "$player", "amount": 100 }
      ]
    }
  ]
}'''
    android_snippet = '''# 1) 一次性注入运行时（用户自己的 APK；之后 mod 不再改 DEX）
java -jar sheep-mobile-patcher.jar patch game.apk -o game-sheep.apk

# 2) 公共目录 /storage/emulated/0/sheep-mod/
#    ├─ my_data_mod/mod.json + game/... + patches/...
#    ├─ my_rules_mod/mod.json + rules/main.json
#    ├─ my_code_mod.jar (mod.json + classes.dex)
#    └─ sheep-mobile.properties (safeMode/disabledMods)

# 3) JVM 代码 mod 转 DEX jar
java -jar sheep-mobile-patcher.jar pack-mod my-mod.jar -o my-code-mod.jar'''
    js_snippet = '''// mod.json: custom.sheep.scripts = ["scripts/main.js"]（路径相对 mod 根目录）
Sheep.on("warDeclare", function (e) {
    var p = Sheep.playerCivilization();
    if (p !== null && e.attackerCivId() === p.id()) {
        e.cancel();
        Sheep.log("cancelled war by " + p.tag());
    }
});
Sheep.on("turnStart", function (e) {
    Sheep.scheduleSeconds(1, function () {
        Sheep.ui().toast("Turn " + e.turn() + " year " + e.year());
    });
});'''
    mixin_snippet = '''@Mixin(AA_Game.class)
public abstract class ExampleLifecycleMixin {
    @Inject(method = "create", at = @At("RETURN"))
    private void sheep$onCreate(CallbackInfo ci) {
        // 任意方法注入仅 PC（Mixin/ASM）；手机端不可用
    }
}'''
    classification_rows = [
        ("核心 Hook（已内置）",
         "67 条 Hook / 22 个目标类；HookTransformer 在三个构建上离线 ASM 校验；通过 GameHooks / SheepApi 事件暴露，部分可取消/可写返回。",
         "hook-registry / HookTransformerTest / AdapterGeneratorTest / adapters/*.json", "PC（Android 固定 33 个包装点）"),
        ("Mixin / ASM 任意注入（高级）",
         "可在任意方法/构造器注入 @Inject/@Redirect 等，或写自定义 ASM mod；不做逐方法预校验，需要开发者自己验证描述符与兼容性。",
         "SpongePowered Mixin + mod.json mixins 配置（不是预置函数表条目）", "仅 PC"),
        ("反射调用（API / Actions / GameContractTest）",
         "由 sheep-api 的 Actions、访问器、ContentLookup、UI 桥接通过反射调用；GameContractTest 对三个支持构建校验硬编码类/字段/方法签名。",
         "SheepApi / Actions / ContentLookup / GameContractTest", "PC + Android 共享基线（部分依赖真机）"),
        ("缺失 / 不兼容",
         "必需 Hook 缺失则安装器拒绝安装/改包；旧构建缺失的新 ScreenIds 字段运行时忽略；Android 未包装的 Hook/可取消事件视为缺失。",
         "AdapterGenerator / GameContractTest / hooks required 标记", "按构建/平台不同"),
    ]
    classification_table = render_table(
        ["接入方式", "说明", "当前数据来源 / 校验", "平台"],
        [{
            "platform": "both",
            "search": f"{c[0]} {c[1]} {c[2]} {c[3]}",
            "cells": [f"<b>{esc(c[0])}</b>", esc(c[1]), f"<code>{esc(c[2])}</code>", esc(c[3])],
        } for c in classification_rows]
    )

    for_developers = [
        ("Java 代码 mod", "实现 `ModInitializer.onLoad`，监听事件、调用 `Actions`/访问器/UI；发布为 jar 或文件夹 mod。", "both"),
        ("JSON 规则 mod", "只写 `mod.json` + `rules/*.json`；无需 Java、无需改 DEX；支持条件、概率、cancel 与内置动作。", "both"),
        ("JavaScript 脚本 mod", "`scripts` 声明 JS 文件，使用 `Sheep` 门面访问全部事件/动作/UI（Nashorn，仅 PC）。", "pc"),
        ("Android DEX 代码 mod", "按同一套 `sheep-api` 编译后用 `pack-mod` 转成 DEX jar，放入公共目录由 `InMemoryDexClassLoader` 加载。", "android"),
    ]
    developer_cards = "".join(
        f'<article class="quick-card" data-filter-item data-platform="{p}" data-search="{esc(title + " " + text)}">'
        f'<h3>{esc(title)} {platform_badge(p)}</h3><p>{inline_code(text)}</p></article>'
        for title, text, p in for_developers
    )

    # ---------------- Platform capability matrix ----------------
    def matrix_badge(state):
        if state == "ok":
            return '<span class="badge both">✅ 可用</span>'
        if state == "no":
            return '<span class="badge no">❌ 不支持</span>'
        return '<span class="badge partial">⚠️ 部分可用</span>'

    matrix_rows = []
    for feature, pc_state, android_state, note in FEATURE_MATRIX:
        matrix_rows.append({
            "platform": "both",
            "search": f"{feature} PC Android {note}",
            "cells": [
                f"<b>{esc(feature)}</b>",
                matrix_badge(pc_state),
                matrix_badge(android_state),
                esc(note),
            ],
        })
    feature_matrix_table = render_table(["能力 / 特性", "PC", "Android", "说明"], matrix_rows)

    # ---------------- Builds / checksums ----------------
    builds = data.get("builds", [])
    build_rows = []
    for b in builds:
        build_rows.append({
            "platform": "pc",
            "search": f"{b['adapterId']} {b['fileName']} {b['exeSha256']} {b['hookCount']} {b['classCount']}",
            "cells": [
                f"<code class='sig'>{esc(b['adapterId'])}</code>",
                f"<code class='desc-code'>{esc(b['fileName'])}</code>",
                f"<span class='ret'>{b['exeSize']:,} B</span>",
                f"<code class='desc-code' title='{esc(b['exeSha256'])}'>{esc(b['exeSha256'][:16])}…</code>",
                f"<span>{b['hookCount']} 条 / {b['classCount']} 类</span>",
                f"<span class='ret'>{b['requiredHooks']} 必需</span>",
                f"<code title='Hook 定义摘要'>{esc(b['hookSignature'])}</code>",
            ],
        })
    builds_table = render_table(["适配器 / 构建", "文件", "大小", "SHA-256（前缀）", "Hook / 目标类", "必需 Hook", "Hook 签名摘要"], build_rows)
    distinct_hook_sigs = len({b["hookSignature"] for b in builds})
    if len(builds) > 1 and distinct_hook_sigs == 1:
        build_note = ("三个支持构建的 Hook 定义完全一致（同一 Hook 签名摘要），共 "
                      f"{builds[0]['hookCount']} 条 Hook / {builds[0]['classCount']} 个目标类；真实差异在游戏文件哈希、"
                      "可选反射目标（ScreenIds / GameContractTest）及 Android 端固定 33 个 Hook 包装点。")
    else:
        build_note = f"共扫描到 {len(builds)} 个适配器，{distinct_hook_sigs} 种不同的 Hook 定义签名；请按构建查看差异。"
    # ---------------- Template ----------------
    data_json = json.dumps(data, ensure_ascii=False, separators=(",", ":")).replace("</", "<\\/")
    template = r'''<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Sheep API 函数表 · __VERSION__</title>
<meta name="description" content="Sheep Mod Loader __VERSION__ API / 事件 / 规则 / Hook 函数表（PC 与 Android 共享基线）">
<style>
:root {
  --bg: #f5f7fb; --panel: #ffffff; --ink: #0f172a; --muted: #64748b;
  --line: #e2e8f0; --line-soft: #eef2f7; --sidebar: #0b1224; --sidebar-ink: #cbd5e1;
  --accent: #2563eb; --accent-soft: #dbeafe; --code-bg: #0f172a; --code-ink: #e2e8f0;
  --green: #15803d; --green-bg: #dcfce7; --amber: #92400e; --amber-bg: #fef3c7;
  --red: #b91c1c; --red-bg: #fee2e2; --radius: 12px;
}
* { box-sizing: border-box; }
html { scroll-behavior: smooth; }
body { margin: 0; background: var(--bg); color: var(--ink); font: 14px/1.65 system-ui, -apple-system, "Segoe UI", "PingFang SC", "Microsoft YaHei", sans-serif; }
a { color: var(--accent); text-decoration: none; }
a:hover { text-decoration: underline; }
code { font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, "Liberation Mono", monospace; font-size: .9em; }
.sidebar { position: fixed; inset: 0 auto 0 0; width: 246px; background: var(--sidebar); color: var(--sidebar-ink); padding: 22px 16px; overflow-y: auto; z-index: 20; }
.brand { display: flex; align-items: center; gap: 10px; padding: 4px 8px 18px; color: #fff; }
.brand-logo { width: 36px; height: 36px; border-radius: 10px; background: linear-gradient(135deg,#38bdf8,#6366f1); display: grid; place-items: center; font-weight: 800; color: #fff; font-size: 18px; }
.brand strong { display: block; font-size: 15px; letter-spacing: .2px; }
.brand small { color: #94a3b8; font-size: 11px; }
.nav-title { font-size: 11px; text-transform: uppercase; letter-spacing: .12em; color: #64748b; margin: 16px 8px 6px; }
.sidebar nav a { display: block; padding: 7px 10px; border-radius: 8px; color: #cbd5e1; font-size: 13px; }
.sidebar nav a:hover { background: rgba(255,255,255,.08); text-decoration: none; color: #fff; }
.sidebar nav a.active { background: rgba(56,189,248,.16); color: #7dd3fc; }
.side-box { margin: 18px 8px 0; padding: 10px 12px; border: 1px solid rgba(148,163,184,.25); border-radius: 10px; font-size: 12px; color: #94a3b8; }
.side-box b { color: #e2e8f0; }
.main { margin-left: 246px; padding: 0 36px 60px; max-width: 1500px; }
.hero { margin: 26px 0 18px; padding: 30px 32px; border-radius: 18px; color: #e2e8f0; background: radial-gradient(1200px 400px at 85% -20%, rgba(56,189,248,.28), transparent 55%), linear-gradient(135deg,#0f172a,#1e293b 60%,#111827); box-shadow: 0 14px 40px rgba(15,23,42,.16); }
.hero h1 { margin: 0 0 8px; font-size: 32px; letter-spacing: -.5px; color: #fff; }
.hero p { margin: 0; color: #cbd5e1; max-width: 860px; }
.hero .badges { display: flex; gap: 8px; flex-wrap: wrap; margin: 14px 0 20px; }
.hero-badge { font-size: 12px; padding: 3px 10px; border-radius: 999px; background: rgba(255,255,255,.1); border: 1px solid rgba(255,255,255,.15); color: #e2e8f0; }
.stats { display: grid; grid-template-columns: repeat(auto-fit, minmax(120px, 1fr)); gap: 10px; margin-top: 20px; }
.stat { background: rgba(255,255,255,.07); border: 1px solid rgba(255,255,255,.11); border-radius: 11px; padding: 10px 12px; }
.stat b { display: block; font-size: 21px; color: #fff; line-height: 1.2; }
.stat span { font-size: 11px; color: #94a3b8; }
.hero-actions { display: flex; gap: 8px; flex-wrap: wrap; margin-top: 16px; }
.btn { border: 1px solid rgba(255,255,255,.22); background: rgba(255,255,255,.08); color: #fff; padding: 6px 12px; border-radius: 8px; cursor: pointer; font: inherit; font-size: 12px; }
.btn:hover { background: rgba(255,255,255,.16); }
.filterbar { position: sticky; top: 0; z-index: 10; display: flex; align-items: center; gap: 10px; flex-wrap: wrap; padding: 11px 14px; margin: 0 0 18px; background: rgba(255,255,255,.92); backdrop-filter: blur(10px); border: 1px solid var(--line); border-radius: 12px; box-shadow: 0 6px 18px rgba(15,23,42,.06); }
.search { flex: 1 1 320px; min-width: 200px; padding: 8px 11px; border-radius: 8px; border: 1px solid var(--line); font: inherit; outline: none; background: #fff; }
.search:focus { border-color: #93c5fd; box-shadow: 0 0 0 3px rgba(59,130,246,.14); }
.seg { display: inline-flex; border: 1px solid var(--line); border-radius: 8px; overflow: hidden; background: #fff; }
.seg button { border: 0; background: transparent; padding: 7px 11px; cursor: pointer; font: inherit; font-size: 12px; color: var(--muted); }
.seg button.active { background: var(--accent); color: #fff; }
.filter-info { font-size: 12px; color: var(--muted); white-space: nowrap; }
.section { margin: 30px 0 0; scroll-margin-top: 74px; }
.section-head { display: flex; align-items: baseline; gap: 10px; flex-wrap: wrap; margin: 0 0 8px; }
.section-head h2 { margin: 0; font-size: 21px; letter-spacing: -.2px; }
.section-head .anchor { color: #94a3b8; font-weight: 400; font-size: 15px; }
.section-desc { margin: 0 0 12px; color: var(--muted); }
.quick-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(220px, 1fr)); gap: 12px; margin: 12px 0 16px; }
.quick-card { background: var(--panel); border: 1px solid var(--line); border-radius: var(--radius); padding: 14px 16px; }
.quick-card h3 { margin: 0 0 6px; font-size: 14px; display: flex; gap: 6px; align-items: center; flex-wrap: wrap; }
.quick-card p { margin: 0; color: var(--muted); font-size: 13px; }
.code-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(320px, 1fr)); gap: 14px; }
.code-card { background: var(--panel); border: 1px solid var(--line); border-radius: var(--radius); overflow: hidden; }
.code-card .code-head { display: flex; justify-content: space-between; align-items: center; gap: 8px; padding: 8px 12px; border-bottom: 1px solid var(--line); font-size: 12px; font-weight: 600; }
.code-card pre { margin: 0; padding: 13px 14px; background: var(--code-bg); color: var(--code-ink); overflow-x: auto; font-size: 12px; line-height: 1.55; max-height: 340px; }
.copy-btn { border: 1px solid var(--line); background: #fff; color: var(--muted); border-radius: 6px; padding: 2px 8px; font: inherit; font-size: 11px; cursor: pointer; }
.copy-btn:hover { color: var(--accent); border-color: #93c5fd; }
.table-wrap { background: var(--panel); border: 1px solid var(--line); border-radius: var(--radius); overflow-x: auto; box-shadow: 0 2px 8px rgba(15,23,42,.03); }
table { width: 100%; border-collapse: collapse; font-size: 13px; }
th { text-align: left; padding: 10px 12px; background: #f8fafc; color: #475569; font-size: 12px; font-weight: 650; border-bottom: 1px solid var(--line); white-space: nowrap; }
td { padding: 9px 12px; border-top: 1px solid var(--line-soft); vertical-align: top; }
tbody tr:hover { background: #f8fbff; }
.code, .sig { color: #1d4ed8; background: #eff6ff; border: 1px solid #dbeafe; border-radius: 5px; padding: 1px 5px; white-space: normal; word-break: break-word; }
code.desc-code { color: #475569; background: #f8fafc; border: 1px solid var(--line-soft); border-radius: 5px; padding: 1px 4px; word-break: break-all; }
.ret { color: #475569; font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace; font-size: 12px; }
.trigger { color: #334155; font-size: 12px; }
.cat-tag { display: inline-block; background: #f1f5f9; color: #475569; border-radius: 999px; padding: 1px 8px; font-size: 11px; white-space: nowrap; }
.badge { display: inline-block; border-radius: 999px; padding: 1px 7px; font-size: 11px; line-height: 1.5; white-space: nowrap; font-weight: 600; }
.badge.both { background: var(--green-bg); color: var(--green); }
.badge.pc { background: var(--accent-soft); color: #1e40af; }
.badge.android { background: #dcfce7; color: #166534; }
.badge.partial { background: var(--amber-bg); color: var(--amber); }
.badge.cancel { background: var(--red-bg); color: var(--red); }
.badge.no { background: var(--red-bg); color: var(--red); }
.badge.req { background: #ede9fe; color: #5b21b6; }
.muted { color: #94a3b8; }
.type-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(310px, 1fr)); gap: 14px; }
.type-card { background: var(--panel); border: 1px solid var(--line); border-radius: var(--radius); padding: 14px 16px; min-width: 0; }
.type-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.type-head h3 { margin: 0; font-size: 15px; color: #1d4ed8; font-family: ui-monospace, monospace; }
.type-card p { margin: 5px 0 9px; color: var(--muted); font-size: 12.5px; }
.method-list { display: flex; flex-wrap: wrap; gap: 5px; max-height: 235px; overflow-y: auto; padding-right: 3px; }
.method-chip { background: #f8fafc; border: 1px solid var(--line); border-radius: 6px; padding: 2px 6px; font-size: 11.5px; color: #334155; }
.type-foot { margin-top: 8px; color: #94a3b8; font-size: 11px; }
.note { background: #eff6ff; border: 1px solid #bfdbfe; color: #1e3a8a; padding: 11px 13px; border-radius: 10px; margin: 10px 0; font-size: 13px; }
.warn { background: #fffbeb; border-color: #fde68a; color: #78350f; }
.callout-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(260px, 1fr)); gap: 12px; }
.callout { background: var(--panel); border: 1px solid var(--line); border-radius: var(--radius); padding: 13px 15px; }
.callout h3 { margin: 0 0 7px; font-size: 14px; }
.callout ul { margin: 0; padding-left: 18px; color: #334155; font-size: 13px; }
.callout li { margin: 3px 0; }
.footer { margin-top: 40px; padding-top: 14px; border-top: 1px solid var(--line); color: #94a3b8; font-size: 12px; display: flex; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
.toast-done { position: fixed; right: 18px; bottom: 18px; background: #0f172a; color: #fff; padding: 8px 12px; border-radius: 8px; font-size: 12px; opacity: 0; transform: translateY(6px); transition: .2s; pointer-events: none; z-index: 99; }
.toast-done.show { opacity: 1; transform: translateY(0); }
@media (max-width: 960px) {
  .sidebar { position: static; width: auto; height: auto; display: flex; flex-wrap: wrap; align-items: center; gap: 6px; padding: 10px 14px; }
  .brand { padding: 0 8px 0 0; }
  .nav-title, .side-box { display: none; }
  .sidebar nav { display: flex; flex-wrap: wrap; gap: 2px; }
  .sidebar nav a { padding: 5px 8px; font-size: 12px; }
  .main { margin-left: 0; padding: 0 16px 40px; }
  .hero { padding: 22px 18px; }
  .hero h1 { font-size: 25px; }
}
@media print {
  .sidebar, .filterbar, .hero-actions, .copy-btn { display: none !important; }
  .main { margin: 0; padding: 0; max-width: none; }
  .hero { box-shadow: none; color: #000; background: #fff; border: 1px solid #ccc; }
  .hero h1, .hero p, .hero-badge, .stat b, .stat span { color: #000; }
  .table-wrap { box-shadow: none; overflow: visible; }
  th, td { font-size: 10px; padding: 4px 6px; }
}
</style>
</head>
<body>
<aside class="sidebar">
  <div class="brand">
    <div class="brand-logo">S</div>
    <div><strong>Sheep API</strong><small>Function Reference · __VERSION__</small></div>
  </div>
  <nav id="nav">
    <div class="nav-title">文档</div>
    <a href="#overview">概览与入口</a>
    <a href="#matrix">平台能力矩阵</a>
    <a href="#quickstart">快速开始</a>
    <a href="#sheepapi">SheepApi 门面</a>
    <a href="#loader">加载器与基础 API</a>
    <a href="#actions">Actions 动作</a>
    <a href="#events">事件表</a>
    <a href="#rules">声明式规则</a>
    <a href="#world">世界访问与内容</a>
    <a href="#ui">UI API</a>
    <a href="#hooks">核心 Hook (PC)</a>
    <a href="#mobile">手机端 Hook</a>
    <a href="#limits">平台与限制</a>
  </nav>
  <div class="side-box">
    <b>Sheep Mod Loader __VERSION__</b><br>
    共享基线：PC + Android<br>
    生成方式：由 <code>scripts/generate-api-html.py</code> 从当前源码可复现生成
  </div>
</aside>
<main class="main">
  <header class="hero">
    <h1>Sheep API 函数表</h1>
    <p>Sheep Mod Loader __VERSION__ 的公开 API、事件、动作、声明式规则与 Hook 目标参考。给 mod 开发者用的“预设接口清单”：PC 端完整能力 + Android 共享基线；所有内容来自当前源码与适配器。</p>
    <div class="badges">
      <span class="hero-badge">API __VERSION__</span>
      <span class="hero-badge">PC + Android 共享基线</span>
      <span class="hero-badge">单文件 HTML · 离线可用</span>
      <span class="hero-badge">PC Hook: __HOOK_COUNT__ 条 / __CLASS_COUNT__ 类</span>
      <span class="hero-badge">Android Hook: __MOBILE_COUNT__ 条</span>
    </div>
    <div class="stats">
      <div class="stat"><b>__SHEEPAPI_COUNT__</b><span>SheepApi 函数</span></div>
      <div class="stat"><b>__LOADER_COUNT__</b><span>加载器/基础函数</span></div>
      <div class="stat"><b>__ACTION_COUNT__</b><span>Actions 动作</span></div>
      <div class="stat"><b>__EVENT_COUNT__</b><span>事件类型</span></div>
      <div class="stat"><b>__RULE_ACTION_COUNT__</b><span>规则动作</span></div>
      <div class="stat"><b>__HOOK_COUNT__</b><span>PC 核心 Hook</span></div>
    </div>
    <div class="hero-actions">
      <button class="btn" id="exportJson">下载 JSON 契约</button>
      <button class="btn" id="printPage">打印 / 另存 PDF</button>
      <button class="btn" id="copyLink">复制页面链接</button>
    </div>
  </header>

  <div class="filterbar">
    <input class="search" id="search" type="search" placeholder="搜索函数、事件、动作、Hook、字段…（例如 warDeclare / addGold / Ui.toast）" autocomplete="off">
    <div class="seg" id="platformFilter" role="group" aria-label="平台筛选">
      <button data-platform="all" class="active">全部</button>
      <button data-platform="pc">PC</button>
      <button data-platform="android">Android</button>
    </div>
    <span class="filter-info" id="filterInfo">显示全部条目</span>
  </div>

  <section class="section" id="overview">
    <div class="section-head"><h2>概览与入口</h2></div>
    <p class="section-desc">Sheep API 采用“加载器 Hook 层 + sheep-api + 数据/规则/脚本/代码 mod”的结构。其他开发者通过下面的预设接口修改游戏内容，不需要直接修改游戏原版文件；Android 端修改工具一次性注入运行时后，mod 放在公共目录即可加载，无需再次改 DEX。</p>
    <div class="callout-grid">
      <div class="callout">
        <h3>三层结构</h3>
        <ul>
          <li><b>sheep-loader</b>：Agent、版本适配、数据覆盖、Mixin、核心 Hook（PC）</li>
          <li><b>sheep-api</b>：事件、动作、世界访问、内容查询、UI、规则（共享基线）</li>
          <li><b>mod</b>：数据 mod / JSON 规则 / JS 脚本（PC）/ Java·DEX 代码 mod</li>
        </ul>
      </div>
      <div class="callout">
        <h3>如何选择扩展方式</h3>
        <ul>
          <li>只改数值/语言/JSON：<b>overlay + JSON 补丁</b>（数据 mod）</li>
          <li>规则化玩法：<b>JSON rules</b>（无需 Java/JS，无需改 DEX）</li>
          <li>复杂逻辑：<b>Java API mod</b>（手机用 <code>pack-mod</code> 转 DEX jar）</li>
          <li>需要代码注入：<b>Mixin</b>（仅 PC）</li>
        </ul>
      </div>
      <div class="callout">
        <h3>平台标记</h3>
        <ul>
          <li><span class="badge both">PC · Android</span> 共享 API / 已接入手机运行时</li>
          <li><span class="badge pc">PC</span> 仅桌面（Mixin/ASM/Nashorn 等）</li>
          <li><span class="badge partial">PC · Android*</span> 共享能力，手机端视 UI/Hook 使用情况</li>
          <li><span class="badge android">Android</span> 手机端专属包装</li>
        </ul>
      </div>
    </div>
  </section>

  <section class="section" id="matrix">
    <div class="section-head"><h2>平台能力矩阵（PC vs Android）</h2><span class="anchor">能力 × 平台，避免按 PC 文档写出手机端跑不了的包</span></div>
    <p class="section-desc">建议 mod 作者先看这张表：PC 完整支持 Mixin/ASM、脚本与 67 条 Hook；Android 为共享基线 + 固定 33 个 DEX 包装点，脚本/Mixin/ASM 原生按钮不可用，部分能力仍需真机验收。</p>
    __FEATURE_MATRIX_TABLE__
  </section>

  <section class="section" id="quickstart">
    <div class="section-head"><h2>快速开始</h2></div>
    <p class="section-desc">给其他开发者的常见接入方式。示例只作接口演示；实际 mod 需要 <code>mod.json</code>（<code>schemaVersion: 3</code>、<code>depends.sheeploader: ">=0.9.0, <2.0.0"</code>、<code>environment</code> 声明平台，sheep 专属字段放在 <code>custom.sheep</code>）。</p>
    <div class="quick-grid">__DEVELOPER_CARDS__</div>
    <div class="code-grid">
      <div class="code-card">
        <div class="code-head"><span>Java 代码 mod（ModInitializer）</span><button class="copy-btn" data-copy-target="code-java">复制</button></div>
        <pre id="code-java">__JAVA_SNIPPET__</pre>
      </div>
      <div class="code-card">
        <div class="code-head"><span>JSON 规则 mod（rules/*.json）</span><button class="copy-btn" data-copy-target="code-rules">复制</button></div>
        <pre id="code-rules">__RULE_SNIPPET__</pre>
      </div>
      <div class="code-card">
        <div class="code-head"><span>Android 离线部署（公共目录加载 mod）</span><button class="copy-btn" data-copy-target="code-android">复制</button></div>
        <pre id="code-android">__ANDROID_SNIPPET__</pre>
      </div>
      <div class="code-card">
        <div class="code-head"><span>JavaScript 脚本 Mod（PC，scripts/）</span><button class="copy-btn" data-copy-target="code-js">复制</button></div>
        <pre id="code-js">__JS_SNIPPET__</pre>
      </div>
      <div class="code-card">
        <div class="code-head"><span>Mixin 注入模板（仅 PC）</span><button class="copy-btn" data-copy-target="code-mixin">复制</button></div>
        <pre id="code-mixin">__MIXIN_SNIPPET__</pre>
      </div>
    </div>
    <h3 class="subhead">接入方式分类（Hook / Mixin / 反射 / 缺失）</h3>
    __CLASSIFICATION_TABLE__
  </section>

  <section class="section" id="sheepapi">
    <div class="section-head"><h2>SheepApi 门面</h2><span class="anchor">sheep.api.SheepApi</span></div>
    <p class="section-desc">API 主入口，全部为静态方法。常量 <code>SheepApi.API_VERSION = "__VERSION__"</code>。所有世界查询按帧快照缓存；动作 API 仅可在主线程调用。</p>
    __SHEEPAPI_TABLE__
  </section>

  <section class="section" id="loader">
    <div class="section-head"><h2>加载器与基础 API</h2><span class="anchor">sheep.loader.api · core · action · resource</span></div>
    <p class="section-desc"><code>ModInitializer</code> 是代码 mod 入口；<code>LoaderContext</code> 提供当前 mod 的日志、配置、资源与主线程调度；事件总线默认同步派发，可用 <code>Dispatch.MAIN_THREAD</code> 投递到主线程。</p>
    __LOADER_TABLE__
  </section>

  <section class="section" id="actions">
    <div class="section-head"><h2>Actions 动作</h2><span class="anchor">SheepApi.actions() → Actions</span></div>
    <p class="section-desc">所有方法返回 <code>ActionResult</code>（<code>ok()/isSuccess()/action()/reason()/error()</code>）。<b>必须在主线程调用</b>；参数非法、不在主线程或游戏方法失败会返回失败原因并写日志，不会破坏游戏状态。</p>
    __ACTIONS_TABLE__
  </section>

  <section class="section" id="events">
    <div class="section-head"><h2>事件表</h2><span class="anchor">sheep.api.event · ScriptFacade 事件名</span></div>
    <p class="section-desc">脚本和 JSON 规则使用“事件名（小写）”订阅；Java mod 使用事件类。<span class="badge cancel">可取消</span> 事件实现 <code>Cancellable.cancel()</code>（仅 PC 核心 Hook 完整接入；Android 端当前为固定 Hook 子集）。</p>
    __EVENTS_TABLE__
  </section>

  <section class="section" id="rules">
    <div class="section-head"><h2>声明式规则</h2><span class="anchor">mod.json → custom.sheep.rules = ["rules/main.json"]</span></div>
    <p class="section-desc">不想写 Java/JS 也能改玩法：规则 mod 是普通数据 mod，<code>RuleEngine</code> 复用事件总线，在 <code>LoaderReadyEvent</code> 前注册监听器。<code>rules/</code> 不计入 overlay；单个规则或动作异常只记录 <code>[rules:mod:file]</code> 日志。</p>
    <div class="note"><b>mod.json 示例：</b> <code>"custom": {"sheep": {"rules": ["rules/main.json"]}}</code>；<code>on</code> 使用上方事件表中的事件名；动作参数支持 <code>$player</code>、<code>$event.&lt;getter&gt;</code> 与文本中的 <code>{event.&lt;getter&gt;}</code> 占位符。手机端共享基线支持 JSON 规则（PC/Android 均可），但手机端不支持 Nashorn JS 脚本；<code>cancel</code> 仅对已接入的可取消事件生效。</div>
    <h3 class="subhead">规则文件字段</h3>
    __RULE_FIELDS_TABLE__
    <h3 class="subhead">when 条件操作符</h3>
    __RULE_OPS_TABLE__
    <h3 class="subhead">规则动作（按顺序执行）</h3>
    __RULE_ACTIONS_TABLE__
  </section>

  <section class="section" id="world">
    <div class="section-head"><h2>世界访问与内容</h2><span class="anchor">sheep.api.game · sheep.api.resource</span></div>
    <p class="section-desc">世界句柄由 <code>SheepApi</code> / <code>ScriptFacade.EVENT_TYPES</code> 等开放；所有方法均为当前源码中的公开方法（参数省略类型细节时可查 <code>docs/API.md</code>）。同一帧内重复调用使用快照缓存。</p>
    <div class="type-grid">__TYPE_CARDS__</div>
  </section>

  <section class="section" id="ui">
    <div class="section-head"><h2>UI API</h2><span class="anchor">sheep.api.ui · Scene2D · NativeUi</span></div>
    <p class="section-desc">基于游戏自带 libGDX Scene2D，逻辑视口 1920×1080（FitViewport）。<code>NativeUi.addButton</code> 通过 ASM 运行时生成原生 Button 子类，仅 PC 可用；手机端可使用共享 Scene2D UI API。</p>
    __UI_TABLE__
  </section>

  <section class="section" id="hooks">
    <div class="section-head"><h2>核心 Hook 目标（PC）</h2><span class="anchor">adapters/__ADAPTER_ID__.json</span></div>
    <p class="section-desc">当前 Steam 2026-12-19 构建适配器（<code>__ADAPTER_SHA__</code>）：<b>__HOOK_COUNT__ 条 Hook / __CLASS_COUNT__ 个目标类</b>。三个支持构建（2024-10-21、2024-10-25、Steam game.jar）均通过离线 ASM 变换校验；hook id 与回调由 <code>SheepHooks</code> 处理。</p>
    <div class="note">Hook id 用于 <code>SheepApi.hooks()</code> 与 <code>HookTransformer</code>；<code>at</code> 为注入点（ENTRY/RETURN），<code>required</code> 为安装器拒绝条件（必需 Hook 缺失则拒绝安装/修改 APK）。</div>
    <h3 class="subhead">构建与校验信息</h3>
    <div class="note">__BUILD_NOTE__ 当前文档由当前源码可复现生成；适配器文件 SHA-256 可在对应 <code>adapters/&lt;sha&gt;.json</code> 中复核。</div>
    __BUILD_TABLE__
    <h3 class="subhead">核心 Hook 目标（Steam 2026-12-19 构建）</h3>
    __HOOKS_TABLE__
  </section>

  <section class="section" id="mobile">
    <div class="section-head"><h2>手机端 Hook 包装</h2><span class="anchor">sheep-mobile-patcher · MobileHookSpec</span></div>
    <p class="section-desc">修改工具对用户 APK 的一次性 DEX 注入：重命名原方法并追加包装方法调用 <code>sheep.mobile.MobileHooks</code>，再嵌入运行时 DEX。之后公共目录 <code>/storage/emulated/0/sheep-mod/</code> 下的数据 mod、规则 mod、DEX 代码 mod 由运行时加载，<b>不需要再改 DEX 本体</b>。</p>
    <div class="note">当前手机端为固定 __MOBILE_COUNT__ 个包装点（含必需 <code>core.create</code>、<code>core.files</code>）。新增 Hook 需要重新打 APK / 更新运行时 DEX；Mixin/ASM、Nashorn 脚本、ASM 原生按钮注入不在手机端支持范围。</div>
    __MOBILE_HOOKS_TABLE__
  </section>

  <section class="section" id="limits">
    <div class="section-head"><h2>平台与已知限制</h2></div>
    <div class="callout-grid">
      <div class="callout">
        <h3>PC 端（完整）</h3>
        <ul>
          <li>ASM Hook + Mixin 运行时注入，不修改原版 <code>aoh3.exe</code>/<code>game.jar</code></li>
          <li>__HOOK_COUNT__ 条核心 Hook / __CLASS_COUNT__ 个目标类；事件、Actions、UI、内容查询完整</li>
          <li>JavaScript 脚本 mod（Nashorn）与 <code>custom.sheep.scriptSandbox</code> 沙箱</li>
          <li>原生按钮注入（ASM 生成 Button 子类）</li>
          <li>JSON 规则、overlay 热重载、SelfTest、诊断/签名/分发工具</li>
        </ul>
      </div>
      <div class="callout">
        <h3>Android 端（共享基线 + 限制）</h3>
        <ul>
          <li>一次性 APK 注入 + 运行时 DEX；公共目录 mod 动态加载（数据/规则/DEX jar）</li>
          <li>内置 <code>sheep.api</code> 自动满足 <code>"depends": {"sheep.api": ">=0.9.0, <2.0.0"}</code></li>
          <li>支持 JSON 规则、SelfTest、<code>reloadData</code> overlay 热重载、<code>readResource</code></li>
          <li>不支持：生效 Mixin/ASM 字节码 mod、嵌套 JAR（需 pack-mod）、Nashorn 脚本、ASM 原生按钮注入</li>
          <li>固定 __MOBILE_COUNT__ 个 Hook 包装点；可取消事件/完整 67 Hook 尚未全部接入，新增 Hook 需重打 APK</li>
        </ul>
      </div>
      <div class="callout">
        <h3>开发与验证提示</h3>
        <ul>
          <li>Java mod 编译依赖 <code>sheep-api</code>（手机端用 <code>sheep-cli mobile pack-mod</code> 转 DEX jar）</li>
          <li><code>mod.json</code> 使用 <code>schemaVersion: 3</code> 与 <code>environment</code>：<code>"pc"</code> / <code>"android"</code> / <code>"*"</code></li>
          <li>规则/脚本/代码 mod 仅影响加载后的运行时；原版文件始终只读</li>
          <li>实机/真机交互尚未全部验收，验证清单见仓库 <code>docs/TESTING.md</code></li>
        </ul>
      </div>
    </div>
  </section>

  <footer class="footer">
    <span>Sheep Mod Loader __VERSION__ · API 函数表 · 离线参考</span>
    <span>源码文档同步：docs/API.md · docs/RULES.md · docs/SCRIPTING.md · docs/MOBILE.md</span>
  </footer>
</main>
<div class="toast-done" id="toast">已复制</div>
<script id="contract-data" type="application/json">__DATA_JSON__</script>
<script>
(function () {
  const contract = JSON.parse(document.getElementById('contract-data').textContent);
  const search = document.getElementById('search');
  const filterInfo = document.getElementById('filterInfo');
  const segButtons = Array.from(document.querySelectorAll('#platformFilter button'));
  const items = Array.from(document.querySelectorAll('[data-filter-item]'));
  let platform = 'all';

  function applyFilter() {
    const q = search.value.trim().toLowerCase();
    let shown = 0;
    items.forEach(function (el) {
      const plat = el.dataset.platform || 'both';
      const text = (el.dataset.search || el.textContent || '').toLowerCase();
      const matchQ = !q || text.indexOf(q) !== -1;
      const matchP = platform === 'all' || (platform === 'pc' ? plat !== 'android' : (plat === 'both' || plat === 'partial' || plat === 'android'));
      const ok = matchQ && matchP;
      el.style.display = ok ? '' : 'none';
      if (ok) shown++;
    });
    filterInfo.textContent = (q || platform !== 'all') ? ('显示 ' + shown + ' / ' + items.length + ' 条') : ('显示全部 ' + items.length + ' 条');
  }
  search.addEventListener('input', applyFilter);
  segButtons.forEach(function (btn) {
    btn.addEventListener('click', function () {
      platform = btn.dataset.platform;
      segButtons.forEach(function (b) { b.classList.toggle('active', b === btn); });
      applyFilter();
    });
  });
  applyFilter();

  // copy code blocks
  const toast = document.getElementById('toast');
  let toastTimer = null;
  function showToast(text) {
    toast.textContent = text || '已复制';
    toast.classList.add('show');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(function () { toast.classList.remove('show'); }, 1400);
  }
  function copyText(text, okMsg) {
    if (navigator.clipboard && window.isSecureContext) {
      navigator.clipboard.writeText(text).then(function () { showToast(okMsg || '已复制'); }, function () { fallbackCopy(text, okMsg); });
    } else {
      fallbackCopy(text, okMsg);
    }
  }
  function fallbackCopy(text, okMsg) {
    const ta = document.createElement('textarea');
    ta.value = text; ta.style.position = 'fixed'; ta.style.opacity = '0';
    document.body.appendChild(ta); ta.select();
    try { document.execCommand('copy'); showToast(okMsg || '已复制'); } catch (e) { showToast('复制失败'); }
    document.body.removeChild(ta);
  }
  document.querySelectorAll('.copy-btn').forEach(function (btn) {
    btn.addEventListener('click', function () {
      const target = document.getElementById(btn.dataset.copyTarget);
      if (target) copyText(target.textContent, '代码已复制');
    });
  });
  document.getElementById('exportJson').addEventListener('click', function () {
    const blob = new Blob([JSON.stringify(contract, null, 2)], { type: 'application/json' });
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = 'sheep-api-contract-__VERSION__.json';
    document.body.appendChild(a); a.click(); document.body.removeChild(a);
    setTimeout(function () { URL.revokeObjectURL(a.href); }, 1500);
    showToast('JSON 契约已下载');
  });
  document.getElementById('printPage').addEventListener('click', function () { window.print(); });
  document.getElementById('copyLink').addEventListener('click', function () { copyText(window.location.href, '链接已复制'); });

  // active sidebar link
  const links = Array.from(document.querySelectorAll('#nav a'));
  const sections = links.map(function (a) { return document.querySelector(a.getAttribute('href')); }).filter(Boolean);
  if ('IntersectionObserver' in window) {
    const io = new IntersectionObserver(function (entries) {
      entries.forEach(function (entry) {
        if (!entry.isIntersecting) return;
        links.forEach(function (a) { a.classList.toggle('active', a.getAttribute('href') === '#' + entry.target.id); });
      });
    }, { rootMargin: '-15% 0px -70% 0px', threshold: 0 });
    sections.forEach(function (s) { io.observe(s); });
  }
})();
</script>
</body>
</html>
'''
    replacements = {
        "__VERSION__": API_VERSION,
        "__ADAPTER_ID__": data["hooksMeta"]["adapterId"],
        "__ADAPTER_SHA__": data["hooksMeta"]["exeSha256"][:12] + "…",
        "__HOOK_COUNT__": str(data["hooksMeta"]["hookCount"]),
        "__CLASS_COUNT__": str(data["hooksMeta"]["classCount"]),
        "__MOBILE_COUNT__": str(len(mobile_hooks)),
        "__SHEEPAPI_COUNT__": str(len(sheepapi)),
        "__LOADER_COUNT__": str(len(loader)),
        "__ACTION_COUNT__": str(len(actions)),
        "__EVENT_COUNT__": str(len(events)),
        "__RULE_ACTION_COUNT__": str(len(RULE_ACTIONS)),
        "__SHEEPAPI_TABLE__": sheepapi_table,
        "__LOADER_TABLE__": loader_table,
        "__ACTIONS_TABLE__": actions_table,
        "__EVENTS_TABLE__": events_table,
        "__RULE_FIELDS_TABLE__": rule_fields_table,
        "__RULE_OPS_TABLE__": rule_ops_table,
        "__RULE_ACTIONS_TABLE__": rule_actions_table,
        "__TYPE_CARDS__": type_cards_html,
        "__UI_TABLE__": ui_table,
        "__HOOKS_TABLE__": hooks_table,
        "__MOBILE_HOOKS_TABLE__": mobile_hooks_table,
        "__DEVELOPER_CARDS__": developer_cards,
        "__FEATURE_MATRIX_TABLE__": feature_matrix_table,
        "__BUILD_TABLE__": builds_table,
        "__BUILD_NOTE__": esc(build_note),
        "__CLASSIFICATION_TABLE__": classification_table,
        "__JAVA_SNIPPET__": esc(java_snippet),
        "__RULE_SNIPPET__": esc(rule_snippet),
        "__ANDROID_SNIPPET__": esc(android_snippet),
        "__JS_SNIPPET__": esc(js_snippet),
        "__MIXIN_SNIPPET__": esc(mixin_snippet),
        "__DATA_JSON__": data_json,
    }
    for key, value in replacements.items():
        template = template.replace(key, value)
    return template


def generate(out_dir):
    out_dir.mkdir(parents=True, exist_ok=True)

    hooks_meta = load_hooks()
    events = load_events()
    actions = load_actions()
    types = load_type_methods()
    data = {
        "meta": {
            "name": "Sheep API Function Reference",
            "version": API_VERSION,
            "platforms": ["PC", "Android"],
            "source": "sheep-loader site generator",
        },
        "builds": load_builds(),
        "featureMatrix": [
            {"feature": f, "pc": pc, "android": android, "note": note}
            for (f, pc, android, note) in FEATURE_MATRIX
        ],
        "hooksMeta": {
            "adapterId": hooks_meta["adapterId"],
            "exeSha256": hooks_meta["exeSha256"],
            "classCount": hooks_meta["classCount"],
            "hookCount": hooks_meta["hookCount"],
        },
        "sheepapi": [
            {"sig": s, "returns": r, "desc": d, "platform": p, "category": c}
            for (s, r, d, p, c) in SHEEP_API
        ],
        "loader": [
            {"category": c, "sig": s, "returns": r, "desc": d, "platform": p}
            for (c, s, r, d, p) in LOADER_API
        ],
        "actions": actions,
        "events": events,
        "rules": {
            "fields": [{"name": n, "desc": d, "type": t, "constraint": r} for (n, d, t, r) in RULE_FIELDS],
            "operators": [{"op": o, "desc": d, "example": e} for (o, d, e) in RULE_OPS],
            "actions": [{"action": a, "params": p, "desc": d} for (a, p, d) in RULE_ACTIONS],
        },
        "types": types,
        "ui": [
            {"iface": i, "sig": s, "returns": r, "desc": d, "platform": p}
            for (i, s, r, d, p) in UI_API
        ],
        "hooks": hooks_meta["hooks"],
        "mobile": {
            "hookSpecs": [
                {"id": i, "owner": o, "method": m, "desc": d, "kind": k, "handler": h, "required": req}
                for (i, o, m, d, k, h, req) in MOBILE_HOOKS
            ]
        },
    }
    html_text = build_html(data)
    (out_dir / "index.html").write_text(html_text, encoding="utf-8")
    (out_dir / "api-contract.json").write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")
    return html_text


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default=str(ROOT / "site" / "sheep-api"))
    ap.add_argument("--check", action="store_true", help="verify committed site matches generator output without writing")
    args = ap.parse_args()
    out_dir = Path(args.out)
    if args.check:
        with tempfile.TemporaryDirectory(prefix="sheep-api-site-") as tmp:
            tmp_out = Path(tmp)
            html_text = generate(tmp_out)
            mismatches = []
            for name in ("index.html", "api-contract.json"):
                expected = out_dir / name
                actual = tmp_out / name
                if not expected.is_file():
                    mismatches.append(f"missing {expected}")
                elif expected.read_bytes() != actual.read_bytes():
                    mismatches.append(f"out of date: {expected}")
            if mismatches:
                for item in mismatches:
                    print(f"[site-check] {item}", file=sys.stderr)
                print("[site-check] Run `python3 scripts/generate-api-html.py` and commit the regenerated site.", file=sys.stderr)
                return 1
            print(f"[site-check] OK: {out_dir / 'index.html'} ({len(html_text.encode('utf-8'))} bytes) matches committed output")
            return 0
    html_text = generate(out_dir)
    print(f"Wrote {out_dir / 'index.html'} ({len(html_text.encode('utf-8'))} bytes)")
    print(f"Wrote {out_dir / 'api-contract.json'}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
