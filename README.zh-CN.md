[English](README.md) | **简体中文**

# QuantumRouting 量子网络路由仿真

本仓库基于 Shouqian Shi 和 Chen Qian 的 [SIGCOMM 2020 论文](https://users.soe.ucsc.edu/~qian/papers/QuantumRouting.pdf)及[原始项目](https://github.com/sshi27/QuantumRouting)。Java 21 模拟有限量子比特、并行链路、纠缠生成与交换，Python 3.12 读取实验数据并生成 PNG 和 PDF。

## 一键运行

**完整实验从头运行共 260,000 个时隙。** 在仓库根目录打开终端，推荐先用 `--plan` 查看规模，或用 `demo` 快速验证仿真和绘图。Windows 双击 [run.bat](run.bat) 会直接启动完整实验。

| 系统 | 只查看计划 | 短演示 | 完整仿真与绘图 |
| --- | --- | --- | --- |
| macOS / Linux | `./run.sh --plan` | `./run.sh demo` | `./run.sh` |
| Windows 命令提示符 | `run.bat --plan` | `run.bat demo` | `run.bat` |
| Windows PowerShell | `.\run.ps1 --plan` | `.\run.ps1 demo` | `.\run.ps1` |

不带参数与指定 `paper` 等效。若脚本没有执行权限，可用 `sh run.sh`。如果 PowerShell 限制脚本执行，可在同一终端使用 `.\run.bat demo` 或 `.\run.bat`。

### 环境要求与自动安装

- 请先安装 **JDK 21**、**Apache Maven**（推荐 3.9 或更高版本）和带 `venv`、pip 的 **Python 3.12**。脚本会检查这些工具并提示缺失项，自动安装范围仅限绘图依赖。
- 脚本会从 `JAVA_HOME`、`PATH` 和常见安装目录查找 JDK 21，macOS 还会通过 `java_home` 查找。请确保 `PATH` 中有 `mvn`。预览模式运行 `mvn compile`，再通过 Maven 向 `quantum.Main` 传递 `--plan`。它会跳过 Python 环境准备、监听、仿真和绘图。
- `demo` 和 `paper` 优先复用已有的兼容环境。首次启动会查找 Python 3.12（Windows 支持 `py -3.12`），创建项目内的 `.venv`，并在其中安装[绘图依赖](src/main/python/requirements.txt)。首次运行前可设置 `PYTHON` 指向解释器路径。已有的 `.venv` 若不兼容或不完整，请先重命名再试。Debian/Ubuntu 若缺少虚拟环境组件，请安装 `python3.12-venv`。
- 首次运行可能需要联网下载 Maven 和 pip 依赖。请将公共脚本 [run.py](run.py) 与启动脚本保存在同一目录。它会在编译前检查绘图依赖并启动监听程序。[完整实验](src/main/resources/config/paper.json)的详细日志需要较多时间和磁盘空间。

- 初始测试在 50 个节点上运行 Online，p 取 0.8 和 0.5，请求对数取 2 至 10，共 2 × 9 × 1,000 = 18,000 个时隙。
- 正式实验执行一轮，每次只改变节点数、度数、p、q、k 或请求对数中的一项。6 种算法覆盖 27 组设置，另有 8 种变体覆盖 10 组请求对数，共 (27 × 6 + 10 × 8) × 1,000 = 242,000 个时隙。

指定 `demo` 时使用 [30 节点演示配置](src/main/resources/config/demo.json)，跳过初始测试，执行 4 种算法 × 4 组请求对数 × 20 个时隙 = 320 个时隙。输出目录为 `results/demo-reference`。

### 一键脚本的执行顺序

macOS、Linux、Windows 批处理和 PowerShell 入口共用同一套流程。完整模式会先在后台启动 Python 绘图监听程序，监听 `../plot/last-plot-data.json`。监听就绪后，脚本自动依次执行以下命令。只需打开一个终端。

```text
mvn compile
mvn exec:java -Dexec.mainClass=quantum.Main
mvn exec:java -Dexec.mainClass=quantum.AnalyticalPlot
mvn exec:java -Dexec.mainClass=quantum.Plot
```

Main 运行期间，监听程序收到初始测试数据就开始绘图。各阶段共用同一个 JSON 文件，脚本会等待当前批次的 PNG 和 PDF 全部写完再进入下一阶段。最后关闭本次启动的监听进程，并列出 `../plot/dist/` 中的图片。运行失败或按 Ctrl+C 时也会清理该进程。请避免在同一目录重复启动监听。监听启动和每批绘图的完成确认分别最多等待 10 分钟，仿真本身不受这个时限约束。

短演示使用相同的 Maven 入口，另行传入演示配置和输出路径。它跳过初始测试，将 7 张理论图和 4 张演示图写入 `results/demo-reference/plot/dist/`。

## 实时网络图和 TXT 日志

在有图形界面的电脑上，两组初始 Online 测试会自动显示实际仿真的 50 节点网络。拖动平移，滚轮缩放，按 `r` 复位。紫红色双圈表示源节点，蓝色双圈表示目的节点。节点上方显示剩余和总量子比特数。绿色链路表示存在成功纠缠，红色表示没有。链路标注依次为成功数、已分配数和总容量。关闭窗口后仿真继续。正式批量任务和短演示没有窗口。启动时短暂显示的第一个窗口用于检查图形环境。如果无法打开窗口，终端会询问是否继续，输入 `Y` 继续或 `N` 退出。无人值守时可给 Java 入口追加 `--headless`，Docker 默认使用该参数。

默认日志目录是 `dist/`。与原版一致，两组初始测试共用 `test-Online.txt`，第二组会覆盖第一组，两组曲线都会保留在初始绘图数据中。每个正式任务写一个 TXT 文件，包含请求、路径、分隔线、拓扑和统计。续跑时跳过前两行后找到分隔线即视为已完成，变更配置时请使用新目录。已有的 `results/paper/dist` 可单独用于绘图。无需 CSV，也不再生成 CSV。

保留原版共享随机数流和默认并发数，线程调度会影响单次结果。需要临时降低负载时可使用 `JAVA_TOOL_OPTIONS=-XX:ActiveProcessorCount=4 ./run.sh`，时隙数量不变。

## 启动选项和诊断

- 执行 `mvn compile` 后运行 `mvn exec:java "-Dexec.mainClass=quantum.Main" "-Dexec.args=50 100 --plan"` 可查看指定节点数的计划，首个数字为基准。去掉 `--plan` 才会启动仿真。默认实验仍使用 `100 50 200 400 800`。
- 终端按时隙打印 `Established`。例如 `12⟷35 × 2` 表示节点 12 和 35 之间建立了两对纠缠。续跑时已完成的任务打印 `skip`。
- `dist/route_storage.txt` 保存路径及环路查询缓存。常规仿真只加载缓存，不执行全网路径枚举。`Topo.getAllRoutes` 和 `Topo.getAllElementCycles` 可单独调用，穷举在大网络上开销很高。
- Python 的 `src.main.python.records.parse_log(path)` 可读取单个 TXT 中的源宿请求、主路径、在线和离线类型、恢复路径及使用量。绘图按配置的轮数读取日志，忽略无关文件。

## 可选的手动分步流程

如需手动分步运行，在 macOS 或 Linux 上先用 `./run.sh demo` 准备环境，再在仓库根目录的第一个终端启动 Python 3.12 监听程序。

```bash
.venv/bin/python -m src.main.python.plot --watch
```

在另一个使用 JDK 21 的终端中逐条运行。每个阶段都会覆盖 `../plot/last-plot-data.json`，请等上一次渲染结束再执行下一条命令。监听程序将 PNG 和 PDF 写入 `../plot/dist/`，按 Ctrl+C 可退出监听。

```bash
MAVEN_SKIP_RC=true mvn compile
MAVEN_SKIP_RC=true mvn exec:java -Dexec.mainClass=quantum.Main
MAVEN_SKIP_RC=true mvn exec:java -Dexec.mainClass=quantum.AnalyticalPlot
MAVEN_SKIP_RC=true mvn exec:java -Dexec.mainClass=quantum.Plot
ls ../plot/dist
```

已有上一版的 TXT 日志时，可直接用下列命令重新绘图，无需启动监听或重跑仿真。读取默认 `dist/` 时省略 `--input results/paper`。

```bash
.venv/bin/python -m src.main.python.plot --input results/paper
```

### Windows PowerShell 分步运行

运行一次 `.\run.bat demo` 后，在第一个终端启动监听。在另一个已选择 JDK 21 的终端中为 Maven 绘图入口设置 `PYTHON`。请等待每批图生成后再运行下一条命令，Main 命令会启动完整仿真。

```powershell
.\.venv\Scripts\python.exe -m src.main.python.plot --watch
```

```powershell
$env:PYTHON = (Resolve-Path .\.venv\Scripts\python.exe).Path
mvn compile
mvn exec:java "-Dexec.mainClass=quantum.Main"
mvn exec:java "-Dexec.mainClass=quantum.AnalyticalPlot"
mvn exec:java "-Dexec.mainClass=quantum.Plot"
Get-ChildItem ..\plot\dist
```

## Docker

镜像使用本地源码构建。仿真容器无窗口，默认执行完整实验。随后依次渲染初始测试、理论图和实验图。

```bash
mkdir -p dist ../plot
docker build -t qr-sim .
docker build --target plot -t qr-plot .
docker run --rm qr-sim --plan
docker run --rm -v "$PWD/dist:/app/dist" -v "$PWD/../plot:/plot" qr-sim
docker run --rm -v "$PWD/../plot:/plot" qr-plot --render
docker run --rm -v "$PWD/../plot:/plot" qr-plot --theory-only
docker run --rm -v "$PWD/dist:/app/dist:ro" -v "$PWD/../plot:/plot" qr-plot
```
