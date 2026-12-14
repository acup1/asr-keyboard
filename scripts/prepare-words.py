"""Rebuild local keyboards' word lists from unmodified FrequencyWords 2018 files."""
from pathlib import Path
import hashlib
import re
import sys

# https://github.com/hermitdave/FrequencyWords/tree/525f9b560de45753a5ea01069454e72e9aa541c6/content/2018
sources = {
    'ru': ('а-яё', '6095f507cc167488ec66ada5a85ac50433503a08ad24a07c6eabdf54352c4e7f',
           'клавиатура микрофон сообщение сообщения напишу перезвоню созвонимся чат голосовое диктовка ссылка интернет спасибо пожалуйста телеграм приветик приложение смартфон'),
    'en': ('a-z', '5351ff405b1126ef555791dd4d9798a48e3e9a501a9fc481a9da957752cfb458',
           'keyboard microphone chat voice message dictation smartphone email internet app android telegram'),
    'uk': ('а-щьюяєіїґ', '881686fe66a168b79f6a9ee2f6cbbf944cfb12bfb7040913ef535cb29bd86ec9',
           'клавіатура мікрофон повідомлення привіт дякую голосове чат диктування смартфон застосунок'),
}
target = Path(__file__).resolve().parents[1] / 'app/src/main/assets/words'


def russian_compounds():
    # Subtitles also contain wrong spellings such as «как-будто». Only promote
    # reviewed combinations to automatic replacements. Keep their source rank.
    pronouns = (
        'кто кого кому кем ком что чего чему чем чём как где куда откуда когда почему зачем '
        'отчего сколько скольких скольким сколькими насколько какой какая какое какие какую '
        'какого какому каком каким каких какими какою чей чья чьё чье чьи чью чьего чьей '
        'чьему чьим чьих чьими чьём чьем который которая которое которые которого которой '
        'которых которому которым которую которыми котором'
    ).split()
    words = [f'{base}-{suffix}' for base in pronouns for suffix in ('то', 'нибудь', 'либо')]
    words += ['кое-' + base for base in (
        'кто кого кому кем что чего чему чем как где куда откуда когда какой какая какое '
        'какие какую какого какому каком каким каких какими'
    ).split()]
    words += (
        'из-за из-под вообще-то наконец-то всё-таки все-таки так-то '
        'поэтому-то потому-то сейчас-то тогда-то теперь-то здесь-то тут-то всего-то '
        'я-то ты-то мы-то вы-то он-то она-то они-то мне-то тебе-то вам-то нам-то '
        'вот-вот чуть-чуть еле-еле давным-давно точно-точно только-только туда-сюда '
        'как-никак во-первых во-вторых в-третьих в-четвёртых в-четвертых в-пятых '
        'по-моему по-твоему по-вашему по-нашему по-своему по-прежнему по-настоящему '
        'по-другому по-новому по-старому по-разному по-любому по-видимому по-хорошему '
        'по-плохому по-быстрому по-русски по-английски по-украински по-немецки '
        'по-французски по-человечески по-дружески по-детски по-взрослому по-честному '
        'ну-ка давай-ка давайте-ка скажи-ка подожди-ка погоди-ка посмотри-ка '
        'довольно-таки прямо-таки плюс-минус более-менее точь-в-точь '
        'всего-навсего просто-напросто бизнес-центр интернет-магазин интернет-сайт '
        'веб-сайт онлайн-курс пресс-релиз пресс-конференция'
    ).split()
    words += [
        'потому что', 'так как', 'как будто', 'как бы', 'что ли', 'то есть', 'хотя бы',
        'вряд ли', 'в общем', 'в смысле', 'всё равно', 'все равно', 'только что',
        'до сих пор', 'на самом деле', 'по крайней мере', 'друг друга', 'к сожалению',
        'на всякий случай', 'между прочим', 'при этом', 'не знаю', 'не могу',
    ]
    return list(dict.fromkeys(words))


for language, (letters, digest, extra) in sources.items():
    data = (Path(sys.argv[1]) / f'{language}_50k.txt').read_bytes()
    assert hashlib.sha256(data).hexdigest() == digest
    words = [line.split()[0].replace('’', "'") for line in data.decode().splitlines() if line.strip()]
    compounds = russian_compounds() if language == 'ru' else []
    accepted = set(compounds)
    joined = {re.sub('[- ]', '', word) for word in compounds}
    words = [word for word in words if word in accepted or
             (word not in joined and re.fullmatch(f"[{letters}]+('[{letters}]+)?", word)
              and 2 <= len(word) <= 23)]
    words[1200:1200] = extra.split()
    words.extend(compounds)
    (target / f'{language}.txt').write_text(''.join(w + '\n' for w in dict.fromkeys(words)), encoding='utf-8')
