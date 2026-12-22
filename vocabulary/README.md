# 英语内容

每个 JSON 文件对应一套词包，[courses.json](courses.json) 保存分类和标题。每条卡片以词包 ID 和词条原文共同标识。同一个词在不同语境下的释义和学习记录可以不同。旧场景包的顺序用于恢复进度，新增词条请追加到末尾。

年级和考试包为先学一下自编的主题精选。年级代表建议学习难度，未按出版社或学期分册，也不覆盖完整考纲。按生活、校园、阅读和学术语境编写中英文例句，拆成不同的重点词。相同例句的重点词间隔编排。考试包保留部分常见词形，以例句里的用法为准。

- 参考 [ECDICT](https://github.com/skywind3000/ECDICT/tree/39cfb9672c0906b63569e0453c2e6abfb9ab182a) 进行选词和释义校对。小学初中参考 zk，高中参考 gk，大学与考试参考 cet4、cet6、ky、ielts、toefl。每组优先排入匹配标签的词，结合 frq 词频排序，另有补充词。[MIT 许可](../app/src/main/assets/ECDICT-LICENSE.txt)
- 美式音标参考 [CMUdict](https://github.com/cmusphinx/cmudict)，转换为宽式 IPA，部分多音词按语境调整。[许可](../app/src/main/assets/CMUdict-LICENSE.txt)
- 英语语音使用 [Kokoro-82M](https://huggingface.co/hexgrad/Kokoro-82M) 预先合成。学习时只播放本地音频。
