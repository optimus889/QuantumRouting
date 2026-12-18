[English](README.md) | **简体中文**

# 量子网络中的并发纠缠路由

本项目是 ACM SIGCOMM 2020 论文 [Concurrent Entanglement Routing for Quantum Networks: Model and Designs](https://users.soe.ucsc.edu/~qian/papers/QuantumRouting.pdf) 的 Kotlin 仿真器。本仓库复刻自 [sshi27/QuantumRouting](https://github.com/sshi27/QuantumRouting)。

量子密钥分发等应用需要在相距较远的节点之间建立端到端纠缠。多跳纠缠建立可能失败，而多个源节点和目的节点对还会争用有限的链路资源。论文研究如何为这些并发请求选择路径，并提出了 Q-CAST 算法。作者的仿真结果显示，Q-CAST 能提高成功建立的远距离纠缠数量。

## 代码导览

| 路径 | 用途 |
| --- | --- |
| [main.kt](src/main/kotlin/quantum/main.kt) | 仿真入口 |
| [configs.kt](src/main/kotlin/quantum/configs.kt) | 网络规模、实验参数和仿真轮数 |
| [algorithm](src/main/kotlin/quantum/algorithm) | Q-PASS、Q-CAST、SLMP 和贪心路由等算法 |
| [topo](src/main/kotlin/quantum/topo) | 节点、链路和网络拓扑 |
| [Visualizer.kt](src/main/kotlin/quantum/Visualizer.kt) | 可视化路由过程，辅助调试 |
| [Plot.kt](src/main/kotlin/quantum/Plot.kt) | 从仿真日志生成绘图数据 |
| [AnalyticalPlot.kt](src/main/kotlin/quantum/AnalyticalPlot.kt) | 生成理论分析图的数据 |
| [utils](src/main/kotlin/utils) | 通用工具函数 |

## 在本机运行

完整实验耗时较长。按原作者的估计，使用 Intel Core i7-7700 运行一轮约需一天，日志占用约 2 GiB。建议准备 16 GiB 内存，为每轮日志和绘图预留足够的磁盘空间。首次下载依赖需要联网。

原项目使用 Java 8 或更高版本、Maven 3.6 或更高版本和 Python 3.8 或更高版本。绘图还需要 TeX Live、Linux Libertine 和 Times New Roman 字体。以下是 Ubuntu 20.04 的安装示例。

```bash
sudo apt update
sudo apt install git default-jdk maven python3 python3-pip texlive fonts-linuxlibertine ttf-mscorefonts-installer
```

将本仓库和原作者的绘图工具克隆到同一父目录。已有本地副本时，跳过相应的克隆命令。

```bash
git clone https://github.com/optimus889/QuantumRouting.git
git clone https://github.com/sshi27/plot.git
cd plot
python3 -m pip install -r requirements.txt
python3 file-watcher.py &
cd ../QuantumRouting
mvn compile
mvn exec:java -Dexec.mainClass=quantum.Main
```

图形环境可用时会显示路由过程。若出现无图形界面的警告，输入 `Y` 并按回车继续。

仿真完成后，在 `QuantumRouting` 目录中运行以下命令，分别生成理论分析图和仿真结果图。保持绘图监听程序运行，图片会写入 `../plot/dist`。

```bash
mvn exec:java -Dexec.mainClass=quantum.AnalyticalPlot
mvn exec:java -Dexec.mainClass=quantum.Plot
ls ../plot/dist
```

## 使用 Docker 无界面运行

在仓库根目录执行下方命令。Docker 会复制本地的 `pom.xml` 和 `src/`，包括尚未提交的修改。修改后需要重新构建镜像。构建时会下载基础镜像和 Maven 依赖，无需克隆任何仓库。

仅运行仿真无需安装 Python 绘图工具。如需生成图片，请先按上文安装绘图依赖，并在宿主机的仓库根目录运行 `(cd ../plot && python3 file-watcher.py) &`，启动已有的绘图工具。

```bash
docker build -t quantum_routing .
mkdir -p dist ../plot
docker run -it --rm \
  -v "$PWD/dist:/root/QuantumRouting/dist" \
  -v "$PWD/../plot:/root/plot" \
  quantum_routing
```

在容器内依次执行以下命令。遇到图形界面警告时，输入 `Y` 并回车。后两条命令用于生成绘图数据，请等上一张图绘制完成后再执行下一条。

```bash
mvn exec:java -Dexec.mainClass=quantum.Main
mvn exec:java -Dexec.mainClass=quantum.AnalyticalPlot
mvn exec:java -Dexec.mainClass=quantum.Plot
```

退出容器后，仿真日志保留在宿主机的 `dist/`，绘图数据写入 `../plot/last-plot-data.json`。启用宿主机绘图工具后，图片保存在 `../plot/dist/`。

## 使用部分日志绘图

[configs.kt](src/main/kotlin/quantum/configs.kt) 中的 `topoRange` 默认为 `(1..1).toList()`，即运行一轮。多轮实验完成一轮后即可绘制全套图。原作者给出的完成标志是出现 `dist/50#2-0.9-3-0.6-6-10-CR.txt`。若第一轮尚未完成，也可以先绘图，部分数据点可能缺失。

保持仿真运行，另开终端进入仓库根目录。用 `ps aux | grep '[f]ile-watcher.py'` 检查监听程序。若没有输出，先启动它。

```bash
(cd ../plot && python3 file-watcher.py) &
```

随后在仓库根目录生成并查看已有结果。

```bash
mvn exec:java -Dexec.mainClass=quantum.Plot
ls ../plot/dist
```

## 添加路由算法

可从 [GreedyHopRouting.kt](src/main/kotlin/quantum/algorithm/GreedyHopRouting.kt) 入手。在 `quantum/algorithm` 目录下创建新类，继承 [Algorithm](src/main/kotlin/quantum/algorithm/AlgorithmBase.kt) 或其子类，实现初始化逻辑以及 P2 和 P4 阶段的路由行为。

```kotlin
abstract fun prepare()
abstract fun P2()
abstract fun P4()
```

## 原项目作者

- Shouqian Shi（sshi27@ucsc.edu）
- Chen Qian（cqian12@ucsc.edu）
