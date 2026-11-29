pluginManagement {
    repositories {
        // 国内镜像优先（顺序即优先级），官方源只做兜底
        maven("https://maven.aliyun.com/repository/gradle-plugin")
        maven("https://maven.aliyun.com/repository/google")
        maven("https://maven.aliyun.com/repository/public")
        maven("https://mirrors.huaweicloud.com/repository/maven/")
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        maven("https://maven.aliyun.com/repository/google")
        maven("https://maven.aliyun.com/repository/public")
        maven("https://maven.aliyun.com/repository/gradle-plugin")
        maven("https://mirrors.huaweicloud.com/repository/maven/")
        // Xposed API（compileOnly，仅编译期需要，镜像里没有）
        maven("https://maven.aliyun.com/repository/jitpack")
        maven("https://jitpack.io")
        maven("https://api.xposed.info/")
        google()
        mavenCentral()
    }
}

rootProject.name = "MIMU Pro"
include(":app")
// ★ 管理端上传器：只给自己用，不进公开发行版
include(":adminapp")
