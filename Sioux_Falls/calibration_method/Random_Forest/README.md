# Random Forest MATSim surrogate (Java 21)

本项目只训练和评估代理模型，不启动 MATSim，不执行参数搜索，不修改 `output_summary` 中的原始结果。

## 当前状态与必须补齐的信息

Java 实现、数据审计、分组划分及合成数据端到端测试已完成。用户已确认全部汇总份额来自对应实际模拟完成后的 iteration 400；KL 口径已由用户提供的 `CalibrationMetrics.java` 确认。**真实数据的正式训练、评估及最终模型重训已完成**，输出位于 `surrogate_output`。不要把 `target/self-test` 中的合成数据结果当成实际模型表现。

`calibration.properties` 的观测目标和 KL 规则已经填写，`calibration.contract.confirmed=true`、`summary.iteration400.confirmed=true`。后者依据用户对汇总数据来源的明确确认，现有原始文件的交叉检查范围仍见下文。

本次真实数据结果（误差单位 pp）：

|测试指标|Random Forest|Mean Predictor|
|---|---:|---:|
|Car MAE / RMSE|3.2405 / 4.0435|15.7755 / 18.2905|
|PT MAE / RMSE|2.1848 / 2.8595|12.0460 / 13.5402|
|Walk MAE / RMSE|1.6530 / 2.1653|6.6108 / 8.2432|
|三模式平均 MAE / RMSE|2.3595 / 3.0228|11.4774 / 13.3580|
|KL prediction MAE (nats)|0.0303006|0.0897017|

平均 MAE / RMSE 相对降低 79.44% / 77.37%。评估模型 OOB 平均 MAE=2.1091 pp、RMSE=2.9218 pp、KL prediction MAE=0.0291990 nats，仅为补充诊断。测试结果只属于 1,109 条训练、312 条测试的评估模型，不是使用全部 1,421 条重训的最终模型的独立测试表现。

`calibration.properties.example` 明确提供完整精度的观测值 `0.39394840090357863 / 0.39007252407561527 / 0.2159790750208061`，已复制到配置。使用自然对数复算 `KL(observed || simulated)`，1,421 条记录全部在 `5e-7` 容差内匹配，最大差值约 `4.92772e-7`；反向仅 9 条匹配。随后提供的 `CalibrationMetrics.evaluate` 确认该方向：使用 `p * (log(p) - log(q))`，p=0 时跳过，p>0 且 q=0 时返回正无穷，无 epsilon、平滑或截断。代理代码已对齐此算术顺序与零值规则，并测试正无穷分支；若评估出现非有限 KL 误差，会明确停止，不隐式平滑。原类的 `KL_LIMIT=0.015` 不参与数据筛选或代理精度评价。模型预测的 KL 必须从预测份额重新计算，不能直接预测或复用记录中的 KL。

原类 `Shares` 的和约束为 `1e-9`；本项目输入汇总 CSV 的舍入容差仍为 `2e-8`，没有调用该 record 构造器或重新归一化。这是已记录的输入校验容差差异，不改变 KL 公式。

## 本地运行

需要 JDK 21 或更新版本；不需要 Python、MATSim 或第三方 Java 依赖。命令在项目根目录执行。`ExecutionPolicy Bypass` 只作用于本次 PowerShell 进程，不更改系统策略。

```powershell
# 审计、去重、划分；可立即运行，不需要 KL 配置
powershell -NoProfile -ExecutionPolicy Bypass -File .\run.ps1 audit

# 单元/集成验证，使用合成数据；包含两次 1000 棵树训练
powershell -NoProfile -ExecutionPolicy Bypass -File .\run.ps1 test

# 填妥 calibration.properties 后正式训练和导出
powershell -NoProfile -ExecutionPolicy Bypass -File .\run.ps1 train

# 可指定新的输出目录，建议每次正式实验使用独立目录
powershell -NoProfile -ExecutionPolicy Bypass -File .\run.ps1 train -OutputDirectory surrogate_output_run2

# 10 轮分组留出验证；划分种子 43..52，森林种子固定 42
# 只写入汇总文件至 surrogate_output/group_validation，不保存逐轮模型、预测或图表
powershell -NoProfile -ExecutionPolicy Bypass -File .\run.ps1 validate
```

## 10 轮分组验证结果

已使用划分种子 **43、44、45、46、47、48、49、50、51、52** 完成验证，森林种子每轮固定 **42**，每轮 1,000 棵树。每种方法的 9 个 repetitions 用同一个划分 RNG 按既有方法顺序打乱，取 7 个训练、2 个测试。先按既有规则全局精确去重，再按保留记录的来源分组；每轮无重复参数或保留来源组跨越训练/测试。每轮重新计算训练均值基线，不使用测试目标训练模型。没有全量重训或写出逐轮模型。

|模式|MAE 均值 ± 标准差（pp）|MAE 最小–最大（pp）|RMSE 均值 ± 标准差（pp）|RMSE 最小–最大（pp）|
|---|---:|---:|---:|---:|
|Car|3.075 ± 0.172|2.765–3.317|3.943 ± 0.202|3.618–4.225|
|PT|2.096 ± 0.155|1.876–2.314|2.735 ± 0.183|2.499–3.041|
|Walk|1.879 ± 0.182|1.600–2.205|2.694 ± 0.378|2.186–3.334|
|三模式平均|2.350 ± 0.119|2.099–2.463|3.124 ± 0.177|2.809–3.353|

KL prediction MAE 为 **0.031234 ± 0.002514 nats**，范围 **0.027114–0.035604**。各轮三模式平均 MAE 相对当轮训练均值基线的降幅平均为 **79.065%**，范围 **78.153%–81.167%**。原种子 42 的平均 MAE=2.359 pp 接近本次均值，但其步行 RMSE=2.165 pp 比这 10 轮均更低；原单次结果对步行大误差的表现相对乐观。

汇总对各轮等权，标准差使用样本标准差（分母 9）；macro RMSE 仍为三个模式 RMSE 的算术平均。各轮留出组会重叠，因此这些值反映划分敏感性，不是置信区间，也不是 10 份独立新数据的测试。该结果不构成 `final_forest.ser` 的独立评估。

最终只保留 `group_validation` 下四个文件：`round_metrics.csv`（集中记录种子、测试组、样本数、各轮 RF/基线指标）、`summary_metrics.csv`（均值、标准差、最小/最大及改善幅度）、`validation_settings.txt`（算法、种子、输入哈希及 KL 配置）与 `run_status.txt`。只有状态为 `COMPLETED grouped validation` 才能使用本次汇总。原正式模型及其评估文件保持不变。

也可在 IntelliJ IDEA 中导入 `pom.xml`，选择 JDK 21，运行 `org.matsim.surrogate.Main`，工作目录设为项目根目录，参数为 `audit` 或 `train`。现有 IDEA 元数据引用 JDK 25，而命令行环境为 Java 21；代码兼容 Java 21，未修改个人 IDE 设置。Maven 可用时执行 `mvn package`，再用 `java -jar target/random-forest-surrogate-1.0.0.jar train`；Maven 的默认测试阶段不会执行本项目的无依赖 SelfTest，请使用上面的 `run.ps1 test`。

## 数据审计结果

四个输入文件：`MCMC.csv`、`Rejction_result.csv`（保留原拼写）、`PSO_result.csv`、`GA_result.csv`。仅读取 `sim_1` 至 `sim_40`；忽略右侧 reference 表、GA generation 行和空白列。按明确的 repetition 与参数名解析，不从上一行猜测重复号，不按接受状态或 KL 好坏筛选。

|项目|结果|
|---|---:|
|预期/读取模拟数|1,440|
|未通过数值完整性检查|0|
|移除重复记录|19|
|重复参数但输出冲突|0|
|唯一参数组|1,421|
|训练集|1,109|
|测试集|312|

|方法|训练 repetitions|测试 repetitions|训练数|测试数|
|---|---|---|---:|---:|
|MCMC|2,3,4,5,6,7,8|1,9|273|79|
|Rejection|2,3,4,5,6,7,9|1,8|280|80|
|PSO|1,2,3,4,5,6,8|7,9|276|73|
|GA|1,2,3,4,5,7,9|6,8|280|80|

种子 42 使用 `java.util.Random`。方法顺序固定为 MCMC、Rejection、PSO、GA；每个方法从排序后的 1..9 开始，依次用同一个 RNG 调用 `Collections.shuffle`，前七个用于训练。相同种子不代表与 NumPy/scikit-learn 的划分或树结构相同。

参数按 CSV 十进制数值精确去重（统一科学记数法、尾零和负零），不做近似舍入。按方法、repetition、simulation 固定顺序保留首条，所有重复来源保存在 `all_source_ids` 和 `duplicate_audit.csv`。组归属只依赖去重后保留记录；重复的其他来源不再构成模型样本。MCMC 初始参数在九次重复中相同，因此跨重复来源出现在追溯字段是正常现象，模型训练/测试输入没有重复参数。

输入份额必须在 [0,1]，和为 1 的容差为 `2e-8`，用于容纳 CSV 的小数截断；不重新归一化。重复输出比较容差 `2e-9`，最大差值全部记录。本次 19 条重复输出差值均为 0。记录必须含有限的六参数、三份额、非负 KL 和正运行时间；这属于汇总表数值检查，并不等价于原始模拟成功日志证明。

目录中仅有每个 repetition 的一份 `modestats.csv`，不是每次 simulation 的完整输出。补齐 `Rejection/7/modestats.csv` 后，全部 36 份均包含 iteration 400：其中 35 份与其 repetition 的 `sim_40` 一致，`PSO/8` 匹配 `sim_24`，其日志也明确引用 `repetition_8/simulations/simulation_024`（完整列表见审计 CSV）。因此不能仅靠这些文件证明其余所有列的完成状态、实际参数或迭代来源。正式训练前的来源确认专门用于补齐这一事实，不会自动将某一模拟的原始输出套用到其他列。

## 实现选择与参数语义

评估了 Tribuo 4.3.2 的 `CARTJointRegressionTrainer`，并读取官方 source JAR 中 `JointRegressorTrainingNode.buildGreedyTree` 与 `splitAtBest`。它支持原生联合输出，但是搜索候选分裂时没有用 `minChildWeight` 排除小于 5 的子节点；该条件在分裂之后决定是否继续扩展节点，不能作为严格的 `min_samples_leaf=5` 使用。

参考：[官方 API](https://tribuo.org/learn/4.3/javadoc/org/tribuo/regression/rtree/CARTJointRegressionTrainer.html)、[4.3.2 官方源码包](https://repo.maven.apache.org/maven2/org/tribuo/tribuo-regression-tree/4.3.2/tribuo-regression-tree-4.3.2-sources.jar)。本环境下载的源码用于核对，不作为运行依赖。

**实现偏离原先“选用 Java 库”的方案：本项目提供独立的 `joint-cart-java-1.0.0`，无第三方 ML 库。** 使用共享树结构的原生多输出 CART，不是三个独立森林。该实现已测试，但不应称为经过第三方库同等规模验证的成熟库替代品。

- 1000 棵树；每个节点无放回均匀选择恰好 2 个特征，遍历可行切分点；若两者均无法合法分裂则成为叶子，不额外抽取特征。
- 候选分裂必须保证两侧各至少 5 个 bootstrap 抽样条目，重复抽中的条目按重数计数。此定义是**bootstrap 抽样计数**，不能声称与按独立原始行计数的其他库完全等价。
- 分裂目标为三个输出 SSE 的算术平均；叶子保存三个目标的均值，森林预测为所有树的均值，因此保留份额和约束至输入容差和浮点精度。无需预测后归一化。
- 每棵树有放回抽取 N 次，N 为当前训练集大小；没有深度/叶子数上限，min_samples_split=2（受叶子限制，实际至少 10 个抽样条目才可能分裂），min_impurity_decrease=0，无剪枝。
- 根种子 42 预先产生每树种子，使用全部 `availableProcessors()` 的固定线程池；按树编号汇总，避免线程调度改变浮点相加顺序。
- OOB 仅平均未抽中该行的树。逐行导出 OOB 树数，零票标记 NA 并从指标分母排除。OOB 是训练样本的补充诊断，不能替代分组独立测试。
- 特征重要性为每树按特征累计的联合 SSE 降低量，树内归一化后求平均，再整体归一化；同时导出评估模型与最终模型的重要性。它属于训练 MDI，可能偏向切分机会多的特征，不能解释为因果效应。
- 没有调参、交叉验证、特征/目标归一化或额外模拟。

## 评估与输出

`train` 先根据确认后的口径复算每条保留记录的 KL，与记录值比较，绝对容差 `5e-7`（容纳科学记数法/汇总小数精度）。不一致时写出 `kl_validation.csv` 并停止，不自动反推或替换公式。

误差为 `100 * (prediction - actual)`，单位 pp。MAE/RMSE 逐模式计算，macro 值为三种模式的算术平均（RMSE 不改用总体 pooled RMSE）。相对改善为 `(baseline - RF) / baseline * 100%`，可为负；baseline 为 0 时输出 NA。KL prediction MAE 为 `mean(abs(KL(predicted, observed) - KL(actual, observed)))`，实际方向以确认的 calibration contract 为准，单位 nats，不乘 100。

Mean Predictor 只使用训练集三个均值，测试样本完全相同。完成 held-out 评估后，用全部 1,421 条唯一样本另行训练最终模型。已有测试指标只属于 `evaluation_forest.ser`；`final_forest.ser` 没有独立测试结果。

默认输出至 `surrogate_output`：

- 审计即生成：`dataset_cleaned.csv`、`data_summary.csv`、`training_data.csv`、`testing_data.csv`、`model_settings.json`。
- 正式训练生成：`test_predictions.csv`、`evaluation_metrics.csv`、`oob_predictions.csv`、`feature_importance.csv`、`runtime_summary.csv`、`baseline_predictions.csv`、`model_comparison.csv`、`evaluation_forest.ser`、`final_forest.ser`。
- 额外追溯文件：`duplicate_audit.csv`、`excluded_records.csv`、`input_checksums.csv`（四个原始 CSV 的 SHA-256）、`split_repetitions.csv`、`iteration400_source_audit.csv`、`kl_validation.csv`、`calibration_contract.properties`、`final_oob_predictions.csv`。
- `plots` 中导出九张 1100×760 PNG：各模式 actual-vs-predicted 含 1:1 线、各模式误差分布、MDI 重要性、MAE 比较、RMSE 比较。
- `run_status.txt` 记录启动、成功或失败。只有 `COMPLETED train` 才表示该目录本次正式实验完整结束；失败后不要混用旧文件。

运行时间记录 Java 版本、CPU 可用核心数、评估模型训练、最终模型训练、预测/指标导出、绘图和审计之后的整个 pipeline 耗时；不代表历史 MATSim 总耗时。

Java 推断示例（六个输入顺序与要求完全一致）：

```java
Forest model = Forest.load(Path.of("surrogate_output/final_forest.ser"));
double[] shares = model.predict(new double[]{waitingPt, constantCar, travelCar, travelPt, constantPt, travelWalk});
// shares: car, pt, walk
```

模型以 Java 序列化保存，包含特征/输出顺序和共享树结构。只加载自己生成的可信文件；类版本需兼容 `serialVersionUID=1`。完整实验口径及输入哈希保存在同目录的元数据中，因此分发模型时应连同元数据一起保留。
