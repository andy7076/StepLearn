'use strict';

function setupButtons(container, choose) {
  const group = document.querySelector(container);
  const controls = Array.from(group.querySelectorAll('button'));
  controls.forEach((control, i) => {
    control.addEventListener('click', () => {
      controls.forEach((b) => b.setAttribute('aria-pressed', String(b === control)));
      choose(i);
    });
  });
  group.hidden = false;
  return controls;
}

const screens = document.querySelectorAll('.device img');
setupButtons('.screens', selected => {
  screens.forEach((screen, i) => { screen.hidden = i !== selected; });
});

const backup = document.getElementById('backup');
const copy = document.getElementById('copy');
if (backup && copy) {
  const message = copy.querySelector('span');
  const fallback = document.getElementById('copy-url');
  let timer;
  copy.hidden = false;
  copy.addEventListener('click', async () => {
    clearTimeout(timer);
    try {
      await navigator.clipboard.writeText(backup.href);
      message.textContent = '已复制';
      fallback.hidden = true;
      timer = setTimeout(() => { message.textContent = '复制备用链接'; }, 2400);
    } catch {
      fallback.value = backup.href;
      fallback.hidden = false;
      fallback.select();
      fallback.setSelectionRange(0, fallback.value.length);
      message.textContent = '请复制下方地址';
    }
  });
}

// A local sample of the English packs. No account, network or saved progress.
const lessons = [
  {
    word: "how's it going", meaning: "最近怎么样",
    cue: "Morning, Ben!", cueZh: "早啊，本！",
    sentence: "Hey, Jess! How's it going?", translation: "嗨，杰丝！最近怎么样？",
    others: ["are you free", "when works for you", "are we still on"]
  },
  {
    word: "split the bill", meaning: "分摊餐费",
    cue: "How should we pay for dinner?", cueZh: "晚饭的钱咱们怎么付？",
    sentence: "Let's split the bill three ways.", translation: "我们三个人平摊吧。",
    others: ["get the check", "try this on", "get my money back"]
  },
  {
    word: "you're breaking up", meaning: "你的声音断断续续",
    cue: "Is my connection any better now?", cueZh: "我这边的网络现在好些了吗？",
    sentence: "Sorry, you're breaking up. Try turning off your camera.", translation: "抱歉，你的声音断断续续的。试试关掉摄像头吧。",
    others: ["I have to drop off", "the line is busy", "my screen froze"]
  },
  {
    word: "what a relief", meaning: "总算松了口气",
    cue: "I found the keys under the couch.", cueZh: "我在沙发底下找到了钥匙。",
    sentence: "What a relief! I thought we'd lost them.", translation: "总算松了口气！我还以为弄丢了呢。",
    others: ["what a coincidence", "what a shame", "fingers crossed"]
  },
  {
    word: "parcel", meaning: "包裹",
    sentence: "A parcel arrived for you this morning.", translation: "你的一个包裹今天早上送到了。",
    others: ["购物小票", "待洗的衣物", "充电器"]
  },
  {
    word: "terminal", meaning: "航站楼",
    sentence: "Our flight leaves from Terminal 2.", translation: "我们的航班从二号航站楼出发。",
    others: ["出发", "行李", "海关"]
  },
  {
    word: "agenda", meaning: "会议议程",
    sentence: "What's first on the agenda?", translation: "会议议程的第一项是什么？",
    others: ["截止时间", "预算", "提案"]
  },
  {"word": "meet", "meaning": "见到", "sentence": "Nice to meet you.", "translation": "很高兴见到你。", "others": ["招待", "忘记", "带来"]},
  {"word": "library", "meaning": "图书馆", "sentence": "Read a story in the library.", "translation": "在图书馆读个故事吧。", "others": ["实验室", "教室", "博物馆"]},
  {"word": "confidence", "meaning": "信心", "sentence": "Don't let a mistake destroy your confidence.", "translation": "别让一次错误摧毁你的信心。", "others": ["习惯", "耐心", "责任"]},
  {"word": "reflect", "meaning": "反映", "sentence": "These paintings reflect the influence of modern art.", "translation": "这些画反映了现代艺术的影响。", "others": ["吸收", "衡量", "建立"]},
  {"word": "apply", "meaning": "申请", "sentence": "I plan to apply for a part-time job to cover my tuition.", "translation": "我计划申请一份兼职来支付学费。", "others": ["提供", "注册", "报销"]},
  {"word": "undermine", "meaning": "削弱", "sentence": "A severe recession can undermine consumer confidence.", "translation": "严重的衰退会削弱消费者信心。", "others": ["强调", "证实", "预测"]},
  {"word": "premise", "meaning": "前提", "sentence": "The argument rests on a premise that few would dispute.", "translation": "这一论证以一个很少有人会质疑的前提为基础。", "others": ["结论", "证据", "分歧"]},
  {"word": "proportion", "meaning": "占比", "sentence": "The proportion of adults who cycle to work doubled over the period.", "translation": "这段时间骑车通勤的成年人比例翻了一番。", "others": ["峰值", "增长", "分布"]},
  {"word": "predator", "meaning": "捕食者", "sentence": "The predator relies on speed to capture its prey.", "translation": "捕食者依靠速度捕获猎物。", "others": ["猎物", "栖息地", "物种"]}
];
const term = document.getElementById('term');
const meaning = document.getElementById('meaning');
const stage = document.getElementById('stage');
const example = document.getElementById('example');
const cue = document.getElementById('cue');
const reply = document.getElementById('reply');
const answers = document.getElementById('answers');
const response = document.getElementById('response');
const next = document.getElementById('next');
const starInvite = document.getElementById('star-invite');
const topics = setupButtons('.topics', selectTopic);
let current = 0;
let passed = false;
let invited = false;

function showCard() {
  const lesson = lessons[current];
  term.lang = reply.firstElementChild.lang = lesson.translation ? 'en' : 'zh-CN';
  term.textContent = lesson.word;
  meaning.textContent = lesson.meaning;
  meaning.hidden = false;
  cue.hidden = !lesson.cue;
  cue.firstElementChild.textContent = lesson.cue || '';
  cue.lastElementChild.textContent = lesson.cueZh || '';
  reply.firstElementChild.textContent = lesson.sentence;
  reply.lastElementChild.textContent = lesson.translation;
  reply.lastElementChild.hidden = !lesson.translation;
  example.hidden = false;
  answers.hidden = true;
  next.hidden = false;
}

function selectTopic(index) {
  current = index;
  passed = false;
  if (starInvite) starInvite.hidden = true;
  document.getElementById('topic-name').textContent = topics[current].textContent;
  stage.textContent = '学习卡';
  response.textContent = '';
  next.textContent = '开始测验';
  showCard();
}

function grade(correct) {
  passed = correct;
  showCard();
  stage.textContent = passed ? '测验通过' : '再看一遍';
  response.classList.toggle('failed', !passed);
  const hint = lessons[current].cue ? '再读一遍完整对话，然后重试。' : '记住这个释义，再试一次。';
  response.textContent = passed ? '答对了！在手机上通过测验后，点「打开」就能启动应用。' : '答错了。' + hint;
  next.textContent = passed ? '换个主题' : '重新答题';
  if (passed && starInvite && !invited) {
    starInvite.hidden = false;
    invited = true;
  }
  term.focus({preventScroll:true});
}

function testWord() {
  const {word, meaning: definition, cue: prompt, sentence, others} = lessons[current];
  const solution = prompt ? word : definition;
  stage.textContent = '小测验';
  response.textContent = '';
  next.hidden = true;
  if (prompt) {
    term.lang = 'zh-CN';
    term.textContent = '补全回应';
    meaning.hidden = true;
    const start = sentence.toLowerCase().indexOf(word.toLowerCase());
    reply.firstElementChild.textContent = sentence.slice(0, start) + '______' + sentence.slice(start + word.length);
  } else {
    meaning.textContent = '选择正确的含义';
    example.hidden = true;
  }
  answers.replaceChildren();
  answers.lang = prompt ? 'en' : 'zh-CN';
  const options = [...others, solution];
  for (let i = options.length - 1; i > 0; i--) {
    const j = Math.floor(Math.random() * (i + 1));
    [options[i], options[j]] = [options[j], options[i]];
  }
  for (const option of options) {
    const button = document.createElement('button');
    button.type = 'button';
    button.textContent = option;
    button.addEventListener('click', () => grade(option === solution));
    answers.append(button);
  }
  answers.hidden = false;
}

next.addEventListener('click', () => {
  if (passed) topics[(current + 1) % lessons.length].click();
  else testWord();
  term.focus({preventScroll:true});
});
selectTopic(0);
