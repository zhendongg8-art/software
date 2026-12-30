package com.example.studyflow

internal data class CatalogPoint(val id: String, val title: String, val chapter: String, val section: String)
internal data class CatalogSection(val id: String, val title: String, val points: List<CatalogPoint>)
internal data class CatalogChapter(val id: String, val title: String, val volume: String, val sections: List<CatalogSection>)

internal object TongjiCatalog {
    const val courseId = "tongji-calculus-7"
    const val title = "高等数学"
    private val directory = """
函数与极限|映射与函数:映射,函数的概念,函数的性质,反函数与复合函数,初等函数;数列的极限:数列极限的定义,收敛数列的性质;函数的极限:自变量趋于有限值的极限,自变量趋于无穷大的极限,函数极限的性质;无穷小与无穷大:无穷小,无穷大;极限运算法则:四则运算法则,复合函数的极限;极限存在准则 两个重要极限:夹逼准则,单调有界准则,两个重要极限;无穷小的比较:高阶与低阶无穷小,等价无穷小替换;函数的连续性与间断点:连续性,间断点的分类;连续函数的运算与初等函数的连续性:连续函数的运算,初等函数的连续性;闭区间上连续函数的性质:最值定理,零点定理,介值定理
导数与微分|导数概念:导数的定义,导数的几何意义,可导与连续的关系;函数的求导法则:四则运算求导,反函数求导,复合函数求导,基本求导公式;高阶导数:二阶导数,高阶导数的计算;隐函数及由参数方程所确定的函数的导数 相关变化率:隐函数求导,参数方程求导,相关变化率;函数的微分:微分的定义,微分的计算,微分在近似计算中的应用
微分中值定理与导数的应用|微分中值定理:罗尔定理,拉格朗日中值定理,柯西中值定理;洛必达法则:零比零型未定式,无穷比无穷型未定式,其他未定式;泰勒公式:泰勒公式,麦克劳林公式;函数的单调性与曲线的凹凸性:单调性的判定,凹凸性与拐点;函数的极值与最大值最小值:极值的判定,最值与应用;函数图形的描绘:渐近线,函数作图;曲率:弧微分,曲率与曲率半径;方程的近似解:二分法,切线法
不定积分|不定积分的概念与性质:原函数,不定积分的性质,基本积分表;换元积分法:第一类换元法,第二类换元法;分部积分法:分部积分公式,分部积分的应用;有理函数的积分:有理函数积分,三角有理式积分,简单无理函数积分;积分表的使用:积分表查用
定积分|定积分的概念与性质:定积分的定义,可积条件,定积分的性质,积分中值定理;微积分基本公式:积分上限函数,牛顿莱布尼茨公式;定积分的换元法和分部积分法:定积分换元法,定积分分部积分法;反常积分:无穷限反常积分,无界函数反常积分;反常积分的审敛法 Γ函数:反常积分审敛法,伽马函数
定积分的应用|定积分的元素法:元素法;定积分在几何学上的应用:平面图形面积,旋转体体积,平行截面体积,平面曲线弧长;定积分在物理学上的应用:变力做功,水压力,引力
微分方程|微分方程的基本概念:微分方程与解,通解与特解;可分离变量的微分方程:分离变量法;齐次方程:齐次方程求解;一阶线性微分方程:一阶线性方程,伯努利方程;可降阶的高阶微分方程:可降阶方程的三种类型;高阶线性微分方程:线性方程解的结构;常系数齐次线性微分方程:特征方程法;常系数非齐次线性微分方程:待定系数法;欧拉方程:欧拉方程的变换;常系数线性微分方程组解法举例:微分方程组的消元法
向量代数与空间解析几何|向量及其线性运算:向量与坐标,向量的线性运算;数量积 向量积 混合积:数量积,向量积,混合积;曲面及其方程:旋转曲面,柱面,二次曲面;空间曲线及其方程:空间曲线方程,空间曲线的投影;平面及其方程:平面方程,两平面的夹角,点到平面的距离;空间直线及其方程:直线方程,直线与平面的关系
多元函数微分法及其应用|多元函数的基本概念:平面点集,多元函数的极限,多元函数的连续性;偏导数:偏导数的定义,高阶偏导数;全微分:全微分的定义,可微条件,全微分的应用;多元复合函数的求导法则:链式法则,全导数;隐函数的求导公式:一个方程的隐函数,方程组的隐函数;多元函数微分学的几何应用:空间曲线的切线与法平面,曲面的切平面与法线;方向导数与梯度:方向导数,梯度;多元函数的极值及其求法:无条件极值,条件极值与拉格朗日乘数法;二元函数的泰勒公式:二元函数泰勒公式;最小二乘法:最小二乘拟合
重积分|二重积分的概念与性质:二重积分定义,二重积分性质;二重积分的计算法:直角坐标计算,极坐标计算,二重积分换元法;三重积分:直角坐标三重积分,柱面坐标,球面坐标;重积分的应用:曲面面积,质心与转动惯量,引力;含参变量的积分:含参积分的连续性,含参积分的求导
曲线积分与曲面积分|对弧长的曲线积分:第一类曲线积分定义,第一类曲线积分计算;对坐标的曲线积分:第二类曲线积分定义,第二类曲线积分计算,两类曲线积分的联系;格林公式及其应用:格林公式,平面曲线积分与路径无关的条件;对面积的曲面积分:第一类曲面积分;对坐标的曲面积分:第二类曲面积分,两类曲面积分的联系;高斯公式 通量与散度:高斯公式,通量与散度;斯托克斯公式 环流量与旋度:斯托克斯公式,环流量与旋度
无穷级数|常数项级数的概念和性质:级数的收敛与发散,收敛级数的基本性质;常数项级数的审敛法:正项级数审敛法,交错级数,绝对收敛与条件收敛;幂级数:收敛半径与收敛域,幂级数的运算;函数展开成幂级数:泰勒级数,初等函数的幂级数展开;函数的幂级数展开式的应用:近似计算,微分方程的幂级数解法,欧拉公式;函数项级数的一致收敛性及一致收敛级数的基本性质:一致收敛,一致收敛级数的性质;傅里叶级数:三角函数系的正交性,傅里叶系数,正弦级数与余弦级数;一般周期函数的傅里叶级数:一般周期的傅里叶展开
    """.trimIndent()
    val chapters = directory.lines().mapIndexed { chapterIndex, line ->
        val (title, content) = line.split("|", limit = 2)
        val chapterId = "tj7-c${chapterIndex + 1}"
        CatalogChapter(chapterId, "第${chapterIndex + 1}章 $title", if (chapterIndex < 7) "上册" else "下册",
            content.split(";").mapIndexed { sectionIndex, section ->
                val (name, children) = section.split(":", limit = 2)
                val sectionId = "$chapterId-s${sectionIndex + 1}"
                CatalogSection(sectionId, "${chapterIndex + 1}.${sectionIndex + 1} $name",
                    children.split(",").mapIndexed { pointIndex, point ->
                        CatalogPoint("$sectionId-p${pointIndex + 1}", point, title, name)
                    })
            })
    }
    val points = chapters.flatMap { it.sections }.flatMap { it.points }
    fun find(value: String) = points.firstOrNull { it.id == value } ?: points.firstOrNull { it.title == value }
    fun initialize(data: StudyData): StudyData {
        val aliases = data.courses.filter { course ->
            course.id != courseId && course.name.trim() in setOf(
                "高等数学", "同济高等数学", "高等数学（上册）", "高等数学（下册）"
            )
        }.map(Course::id).toSet()

        fun canonicalCourse(id: String) = if (id in aliases) courseId else id
        val courses = data.courses.filterNot { it.id in aliases }.map { course ->
            if (course.id == courseId) course.copy(name = title) else course
        }.ifEmpty { listOf(Course(id = courseId, name = title)) }
        val finalCourses = if (courses.any { it.id == courseId }) courses
        else courses + Course(id = courseId, name = title)

        return data.copy(
            courses = finalCourses.distinctBy(Course::id),
            materials = data.materials.map { material ->
                val courseId = canonicalCourse(material.courseId)
                material.copy(courseId = courseId, knowledgeId = material.knowledgeId.ifBlank {
                    if (courseId == TongjiCatalog.courseId) find(material.knowledge)?.id.orEmpty() else ""
                })
            },
            cards = data.cards.map { it.copy(courseId = canonicalCourse(it.courseId)) },
            mistakes = data.mistakes.map { it.copy(courseId = canonicalCourse(it.courseId)) },
            practice = data.practice.map { it.copy(courseId = canonicalCourse(it.courseId)) },
            topicPreferences = data.topicPreferences.map { it.copy(courseId = canonicalCourse(it.courseId)) },
            plans = data.plans.map { it.copy(id = canonicalCourse(it.id)) }.distinctBy(StudyPlan::id),
            planSessions = data.planSessions.map { it.copy(courseId = canonicalCourse(it.courseId)) },
            studyOutline = data.studyOutline.map { it.copy(courseId = canonicalCourse(it.courseId)) },
            learningIssues = data.learningIssues.map { it.copy(courseId = canonicalCourse(it.courseId)) },
            topicProgress = data.topicProgress.map { it.copy(courseId = canonicalCourse(it.courseId)) },
            tutoring = data.tutoring.map { it.copy(courseId = canonicalCourse(it.courseId)) },
            spacedRepetition = data.spacedRepetition.map { it.copy(courseId = canonicalCourse(it.courseId)) }
        )
    }
}
