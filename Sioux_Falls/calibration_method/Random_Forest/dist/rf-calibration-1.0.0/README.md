# Random Forest calibration 接入包

本包提供全量训练模型 `final_forest.ser`（1,421 条样本、1,000 棵树、森林种子 42），以及与模型兼容的 Java 推断类。它预测 MATSim 三模式份额，不运行 MATSim，也不直接产生最优参数。

## 环境与文件

- JDK 21 或更新版本，无第三方运行依赖。
- `lib/random-forest-surrogate-1.0.0.jar`：模型类及 `SurrogateEvaluator` 接口。
- `model/final_forest.ser`：全量训练模型；只加载本项目可信模型。
- `metadata/calibration_contract.properties`：完整精度观测份额和 KL 计算口径。
- `metadata/feature_ranges.csv`：训练样本各参数最小/最大值，仅供覆盖范围参考，不是各校准方法的搜索边界，也不代表范围内所有组合都有数据覆盖。
- `metadata/model_settings.json`、`input_checksums.csv`、`training_run_status.txt`：训练配置和来源记录。
- `metadata/evaluation_metrics.csv`：原 1,109/312 留出评估结果，不是本全量模型的独立测试成绩。
- `examples/Example.java`：最小调用示例；`VerifyPackage.java`：接口与四线程一致性验证。
- `SHA256SUMS.csv`：包内文件哈希；`verification.txt`：打包验证结果。

## 先运行示例

解压后，在本文件所在目录打开 PowerShell：

```powershell
java -cp lib/random-forest-surrogate-1.0.0.jar examples/Example.java
java -cp lib/random-forest-surrogate-1.0.0.jar examples/VerifyPackage.java
```

示例默认参数来自已有训练样本，只用于联调，不是独立精度验证或推荐最优参数。也可按下述顺序在命令末尾提供六个数值。`expected_example_output.txt` 是当前模型的参考输出。

## 参数接口

|位置|参数|约定|
|---|---|---|
|1|waitingPt|与训练 CSV 中 waitingPt 的含义和单位完全一致，不传等待分钟数替代|
|2|constant.car|汽车模式常数|
|3|marginalUtilityOfTraveling_util_hr.car|汽车旅行时间边际效用，util/hr|
|4|marginalUtilityOfTraveling_util_hr.pt|公共交通旅行时间边际效用，util/hr|
|5|constant.pt|公共交通模式常数|
|6|marginalUtilityOfTraveling_util_hr.walk|步行旅行时间边际效用，util/hr|

输入必须是有限数值。不做标准化、单位转换或自动截断。返回 `car/pt/walk` 是 0–1 份额，不是 0–100 百分数；不要乘 100 后交给 KL。模型保留份额和至输入舍入容差，不进行预测后归一化。

## 接到单独的 calibration 项目

每个项目分别引入 `lib` 中的 JAR。在 IDEA 的模块依赖中添加它，或安装到本地 Maven 仓库：

```powershell
mvn install:install-file -Dfile=lib/random-forest-surrogate-1.0.0.jar -DgroupId=org.matsim.surrogate -DartifactId=random-forest-surrogate -Dversion=1.0.0 -Dpackaging=jar -DgeneratePom=true
```

然后在项目 pom.xml 添加：

```xml
<dependency>
  <groupId>org.matsim.surrogate</groupId>
  <artifactId>random-forest-surrogate</artifactId>
  <version>1.0.0</version>
</dependency>
```

在程序启动时加载一次（集成时建议从配置读取绝对路径）：

```java
import java.nio.file.Path;
import org.matsim.surrogate.SurrogateEvaluator;

var evaluator = SurrogateEvaluator.load(
    Path.of("D:/your-package/model/final_forest.ser"),
    Path.of("D:/your-package/metadata/calibration_contract.properties")
);
```

在候选参数评估位置调用，变量值从各方法自己的候选解取得：

```java
var result = evaluator.evaluate(new SurrogateEvaluator.Parameters(
    waitingPt, constantCar, travelCar, travelPt, constantPt, travelWalk
));
double predictedObjective = result.predictedKl(); // 最小化该代理评分
double[] predictedShares = result.shares();       // car, pt, walk
```

KL 为自然对数 `KL(observed || predicted)`，无平滑：观测值为零的项跳过，观测为正而预测为零则为正无穷。适配器使用随包配置中的观测值，不自动根据各项目配置改变。不要在调试时误用另一组观测目标。

本项目的输入舍入容差为 2e-8；如果直接构造你原来容差为 1e-9 的 `CalibrationMetrics.Shares`，可能触发校验。适配器不调用该构造器，直接按原算术顺序计算 KL；不要为通过检查而悄悄归一化。

## 四个方法与结果验证

四个项目可分别启动，各自加载同一份模型；一个进程中的只读 evaluator 也可供多线程共享。每个方法使用独立随机数、日志和输出目录。不要在每个候选评估时重新加载模型。

PSO/GA 可用 predictedKl 引导搜索。MCMC/Rejection 若用于后验或近似后验采样，直接替换接受评分会改变目标分布，需要另行设计接受规则；接口接通不等于统计正确性已经验证。

此模型不判断真实校准是否达标。候选参数最终仍需运行同口径的 MATSim（iteration 400），记录真实份额与真实 KL。不要把 predictedKl 小于 0.015 直接当作真实达标。新增真实模拟输出可供后续重训。

此包不包含原始模拟数据、训练输出目录或各方法的业务代码。无需把模型的内部训练类复制或改名；Java 序列化依赖原包名和兼容的 Forest 类。
