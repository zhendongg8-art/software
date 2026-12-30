# 崩溃栈可读性：保留行号与源文件名，配合 mapping.txt 反混淆。
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# 本应用的状态编解码、加密备份与网络层都是手写 JSON 解析，不依赖反射。
# PdfBox-Android、latex-renderer 等第三方库自带 consumer rules，这里不重复声明。
