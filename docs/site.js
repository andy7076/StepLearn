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

// A local sample of the bundled vocabulary. No account, network or saved progress.
const lessons = [
  ['parcel', '包裹', 'A parcel arrived for you this morning.', '今天早上有个包裹寄给你。', ['购物小票','待洗的衣物','充电器']],
  ['terminal', '航站楼', 'Our flight leaves from Terminal 2.', '我们的航班从二号航站楼出发。', ['出发','行李','海关']],
  ['agenda', '会议议程', "What's first on the agenda?", '会议议程的第一项是什么？', ['截止时间','预算','提案']],
  ['循序渐进', '按步骤逐渐深入', '练长跑要循序渐进，先从一公里开始。', '', ['从一件事类推到其他事','事情没做完就放弃','反复练习就能掌握窍门']]
];
const term = document.getElementById('term');
const meaning = document.getElementById('meaning');
const stage = document.getElementById('stage');
const example = document.getElementById('example');
const answers = document.getElementById('answers');
const response = document.getElementById('response');
const next = document.getElementById('next');
const topics = setupButtons('.topics', selectTopic);
let current = 0;
let passed = false;

function selectTopic(index) {
  current = index;
  const [word, definition, sentence, translation] = lessons[current];
  passed = false;
  document.getElementById('topic-name').textContent = topics[current].textContent;
  term.lang = example.firstElementChild.lang = translation ? 'en' : 'zh-CN';
  term.textContent = word;
  meaning.textContent = definition;
  stage.textContent = '学习卡';
  example.firstElementChild.textContent = sentence;
  example.lastElementChild.textContent = translation;
  example.lastElementChild.hidden = !translation;
  example.hidden = false;
  answers.hidden = true;
  response.textContent = '';
  next.hidden = false;
  next.textContent = '开始测验';
}

function testWord() {
  const [, solution, , , alternatives] = lessons[current];
  stage.textContent = '小测验';
  meaning.textContent = '选择正确的含义';
  response.textContent = '';
  next.hidden = true;
  example.hidden = true;
  answers.replaceChildren();
  const options = [...alternatives, solution];
  for (let i = options.length - 1; i > 0; i--) {
    const j = Math.floor(Math.random() * (i + 1));
    [options[i], options[j]] = [options[j], options[i]];
  }
  for (const option of options) {
    const button = document.createElement('button');
    button.type = 'button';
    button.textContent = option;
    button.addEventListener('click', () => {
      passed = option === solution;
      stage.textContent = passed ? '测验通过' : '再看一遍';
      meaning.textContent = solution;
      answers.hidden = true;
      example.hidden = false;
      response.classList.toggle('failed', !passed);
      response.textContent = passed ? '答对了！在手机上，现在就能继续使用原应用。' : '答错了。记住这个释义，再试一次。';
      next.textContent = passed ? '换个主题' : '重新答题';
      next.hidden = false;
      term.focus({preventScroll:true});
    });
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
