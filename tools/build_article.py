"""Сборка статьи по ГОСТ в формате примера statya.docx.

Использование:
    python build_article.py --out article.docx [--pages pages.json]
    python build_article.py --figures figures/      # только рисунки
"""

from __future__ import annotations

import argparse
import json
import re
from pathlib import Path

from docx import Document
from docx.enum.section import WD_SECTION
from docx.enum.table import WD_TABLE_ALIGNMENT
from docx.enum.text import WD_ALIGN_PARAGRAPH, WD_BREAK, WD_LINE_SPACING, WD_TAB_ALIGNMENT, WD_TAB_LEADER
from docx.oxml import OxmlElement
from docx.oxml.ns import qn
from docx.shared import Cm, Pt, RGBColor

FONT = "Times New Roman"
BODY = 14
SMALL = 12

# --------------------------------------------------------------------------
# Список литературы. Ключи заменяются номерами в порядке первого упоминания.
# --------------------------------------------------------------------------
REFS = {
    "zawacki": "Zawacki-Richter O., Marín V. I., Bond M., Gouverneur F. Systematic review of research "
    "on artificial intelligence applications in higher education – where are the educators? // "
    "International Journal of Educational Technology in Higher Education. – 2019. – Vol. 16, No. 1. – "
    "Art. 39. – URL: https://doi.org/10.1186/s41239-019-0171-0 (дата обращения: 10.12.2026).",
    "kasneci": "Kasneci E., Sessler K., Küchemann S. et al. ChatGPT for good? On opportunities and "
    "challenges of large language models for education // Learning and Individual Differences. – 2023. – "
    "Vol. 103. – Art. 102274. – URL: https://doi.org/10.1016/j.lindif.2023.102274 "
    "(дата обращения: 10.12.2026).",
    "holmes": "Holmes W., Tuomi I. State of the art and practice in AI in education // European Journal "
    "of Education. – 2022. – Vol. 57, No. 4. – P. 542–570. – URL: https://doi.org/10.1111/ejed.12533 "
    "(дата обращения: 10.12.2026).",
    "swiecki": "Swiecki Z., Khosravi H., Chen G. et al. Assessment in the age of artificial intelligence // "
    "Computers and Education: Artificial Intelligence. – 2022. – Vol. 3. – Art. 100075. – URL: "
    "https://doi.org/10.1016/j.caeai.2022.100075 (дата обращения: 10.12.2026).",
    "laravel": "Laravel 12.x Documentation. – URL: https://laravel.com/php/docs/12.x "
    "(дата обращения: 10.12.2026).",
    "sanctum": "Laravel Sanctum. – URL: https://laravel.com/php/docs/12.x/sanctum "
    "(дата обращения: 10.12.2026).",
    "fz152": "Федеральный закон от 27.07.2006 № 152-ФЗ «О персональных данных» (последняя редакция). – "
    "URL: https://www.consultant.ru/document/cons_doc_LAW_61801/ (дата обращения: 10.12.2026).",
    "pg": "PostgreSQL 16.16 Documentation. – URL: https://www.postgresql.org/docs/16/index.html "
    "(дата обращения: 10.12.2026).",
    "openai": "OpenAPI specification for the OpenAI API. – URL: https://github.com/openai/openai-openapi "
    "(дата обращения: 10.12.2026).",
    "nuxt": "Nuxt 3 Documentation. Introduction. – URL: "
    "https://nuxt.com/docs/3.x/getting-started/introduction (дата обращения: 10.12.2026).",
    "compose": "Docker Compose. – URL: https://docs.docker.com/compose/ (дата обращения: 10.12.2026).",
    "composeprod": "Use Compose in production. – URL: https://docs.docker.com/compose/how-tos/production/ "
    "(дата обращения: 10.12.2026).",
    "compose2026": "Jetpack Compose. – URL: https://developer.android.com/compose "
    "(дата обращения: 10.12.2026).",
    "swiftui": "SwiftUI. – URL: https://developer.apple.com/documentation/swiftui/ "
    "(дата обращения: 10.12.2026).",
}

# --------------------------------------------------------------------------
# Содержимое статьи: (тип, аргумент)
#   h1 / h2 / h3 — заголовки; p — абзац; pagebreak; figure; table; caption
# --------------------------------------------------------------------------
CONTENT = [
    ("pagebreak", None),
    ("h1", "Введение"),
    ("p", "Проверка знаний остаётся одной из самых трудоёмких частей учебного процесса: при росте числа "
          "студентов преподаватель одновременно составляет задания, принимает ответы и готовит отчётность. "
          "Обзоры применений искусственного интеллекта в высшем образовании "
          "показывают, что оценивание входит в число основных направлений автоматизации наряду с "
          "прогнозированием успеваемости и адаптивным обучением {zawacki}; при этом готовые инструменты "
          "редко встраиваются в организационные процедуры вуза {holmes}."),
    ("p", "Появление больших языковых моделей изменило возможности таких систем: модель формулирует вопросы "
          "по учебному материалу и разбирает свободный ответ студента {kasneci}. Однако результат зависит "
          "от формулировки задания и меняется от запуска к запуску. Поэтому модель не может быть "
          "единственным источником истины: балл должен "
          "вычисляться по проверяемым правилам, а вмешательство человека — оставаться возможным {swiecki}."),
    ("p", "Объект исследования — процесс автоматизированной оценки знаний в вузе; предмет — архитектура и "
          "реализация платформы, объединяющей веб-кабинет, мобильные приложения и серверную часть с "
          "облачной моделью."),
    ("p", "Цель работы — разработать платформу, которая проводит попытки по единым правилам, генерирует "
          "задания по материалам и проверяет свободные ответы облачной моделью, сохраняя результаты в "
          "общей базе. Задачи: сформулировать требования и роли, "
          "спроектировать модель данных и экзаменационный поток, встроить облачную модель, реализовать "
          "клиенты и подготовить развёртывание в Docker."),
    ("p", "В работе применены анализ публикаций и документации, проектирование, прототипирование, "
          "автоматические тесты и сквозные сценарии. Результат — работающий прототип и воспроизводимый "
          "контур развёртывания."),

    ("pagebreak", None),
    ("contents", None),
    ("pagebreak", None),

    ("h1", "Основная часть"),
    ("h2", "1 Постановка задачи и выбор подхода"),
    ("h3", "1.1 Требования к платформе"),
    ("p", "Платформа должна поддерживать три роли. Пользователь (студент) проходит попытки и видит свою "
          "статистику; преподаватель проверяет результаты и материалы; администратор управляет пользователями, "
          "предметами и настройками модели. Разделение прав проверяется на сервере, а не в интерфейсе."),
    ("p", "Экзаменационная часть формулируется так. По предмету задаются число вопросов в билете, "
          "длительность, проходной балл, число попыток и окно доступа. Вопрос содержит эталонные ключевые "
          "пункты с цитатами из материала. Студент видит прогресс, может пропустить вопрос и вернуться к нему "
          "до завершения попытки; оставшееся время и сроки проверяются сервером."),
    ("p", "Дополнительно требуются загрузка и скачивание материалов, генерация вопросов по материалу, журнал "
          "диалога по попытке, статистика и выгрузка результатов, а также две версии оформления для разных "
          "подразделений. Клиенты публикуются в магазинах приложений, поэтому ключ модели и служебные секреты "
          "не могут храниться в приложении."),

    ("h3", "1.2 Единый сервер и клиентские приложения"),
    ("p", "Выбран вариант с единым сервером: Laravel принимает запросы веб-кабинета по сессиям с "
          "CSRF-защитой, а мобильные приложения — по токенам Sanctum {laravel} {sanctum}. Все правила — выбор "
          "вопросов, лимиты, сроки, подсчёт баллов — выполняются на сервере, поэтому клиент не может повлиять "
          "на результат."),
    ("p", "Альтернатива с генерацией вопросов и проверкой ответов на устройстве отклонена: она требует ключа "
          "на клиенте, делает поведение версий неодинаковым и усложняет обновление. Клиенты отвечают за "
          "интерфейс и локальный кэш, сервер — за данные и решения. Такая схема соответствует и требованиям "
          "магазинов: приложение не хранит секретов, а аккаунт можно удалить вместе с данными."),
    ("figure", ("fig1.png", "Рисунок 1 – Архитектура платформы")),

    ("h2", "2 Серверная часть и модель данных"),
    ("h3", "2.1 Роли и разграничение доступа"),
    ("p", "Роли хранятся в базе, права проверяются middleware и политиками. Преподаватель получает те же "
          "возможности, что администратор, кроме управления пользователями и предметами: попытка изменить их "
          "возвращает отказ. Каждое значимое действие пишется в журнал аудита."),
    ("p", "Персональные данные обрабатываются по требованиям законодательства: собирается минимум (ФИО, "
          "адрес электронной почты, направление), доступ ограничен ролью, удаление аккаунта переводит запись "
          "в состояние удаления, а физическая очистка выполняется отдельной командой по расписанию {fz152}. "
          "Вход ограничен по частоте попыток, письма подтверждения отправляются через SMTP."),

    ("h3", "2.2 Экзаменационный поток"),
    ("p", "Попытка создаётся по предмету и фиксирует набор вопросов в отдельной таблице: позиция, текст, "
          "ключевые пункты, статус, ответ, балл и комментарий. Статусы — «не отвечен», «отвечен», "
          "«пропущен» — позволяют отличить пропуск от пустого ответа и корректно считать прогресс. "
          "Записи хранятся в PostgreSQL и связаны внешними ключами, поэтому выборка вопросов и подсчёт "
          "итогов не зависят от клиента {pg}."),
    ("p", "Завершение попытки закрывает её для изменений и запускает проверку. Проверка не выполняется на "
          "клиенте: сервер сам сопоставляет ответы с ключевыми пунктами и возвращает итоговые баллы, процент "
          "и оценку. Если проверка недоступна, ответ помечается как требующий проверки, а не получает ноль."),
    ("p", "Офлайн-снимок, который присылают мобильные клиенты, тоже пересчитывается: сервер создаёт записи "
          "вопросов попытки и игнорирует присланные клиентом проценты и оценки. Это устраняет расхождение "
          "между версиями приложения и защищает итог от подмены."),
    ("p", "Сервер проверяет число завершённых попыток и окно доступа до создания новой; активная "
          "незавершённая попытка возвращается вместо дубликата, а просроченная закрывается. Результаты "
          "доступны администратору и преподавателю в виде сводки и выгрузки CSV; выборка фильтруется по "
          "предмету, направлению и периоду."),
    ("figure", ("fig2.png", "Рисунок 2 – Последовательность экзаменационной попытки")),

    ("h3", "2.3 Облачная модель: генерация и проверка"),
    ("p", "Модель вызывается отдельным сервисом ai-agent по OpenAI-совместимому интерфейсу {openai}. Адрес, "
          "ключ и имя модели задаются переменными окружения; ключ не попадает ни в клиенты, ни в репозиторий. "
          "Сервер передаёт в сервис выбранную в админке модель и активную версию промпта."),
    ("p", "При генерации модель получает фрагмент материала и должна вернуть вопрос и два–четыре ключевых "
          "пункта с дословными цитатами. Ответ проверяется: цитата должна присутствовать в материале, вопрос — "
          "содержать один вопросительный знак и не быть составным, пункты — быть утверждениями. Не прошедший "
          "проверку ответ отбрасывается, и запрос повторяется. Чтобы вопрос не охватывал несколько тем сразу, "
          "длинный фрагмент сужается до смыслового окна."),
    ("p", "При проверке ответа модель оценивает каждый ключевой пункт как «полностью», «частично» или «не "
          "зачтён» и приводит подтверждение из ответа. Балл вычисляется по весам пунктов, поэтому итог "
          "воспроизводим и объясним. Если модель недоступна, для вопросов с пунктами применяется "
          "детерминированная сверка по словам, а без пунктов ответ помечается как требующий проверки."),
    ("p", "Такой порядок оставляет модель инструментом, а не судьёй: тексты заданий и промпты редактируются "
          "в админке, версии сохраняются, а ключ и параметры вызова остаются на сервере."),

    ("h2", "3 Клиентские приложения"),
    ("h3", "3.1 Веб-кабинет"),
    ("p", "Веб-кабинет реализован на Nuxt {nuxt}. Он содержит экран попытки с таймером, навигатором по "
          "вопросам, индикатором прогресса и журналом диалога, кабинет студента со статистикой по предметам, "
          "а также админ-панель: пользователи, предметы, вопросы, материалы, модели и промпты, результаты и "
          "выгрузка в CSV."),
    ("p", "В экране попытки есть голосовой ввод ответа и озвучивание вопроса средствами браузера; разрешение "
          "на микрофон запрашивается по нажатию, а не при загрузке страницы. Оформление задаётся переменной "
          "окружения: один и тот же код разворачивается как версия для кафедры вычислительной техники или для "
          "РИТГ, различаясь подписями, цветами и наборами ролей."),

    ("h3", "3.2 Мобильные приложения"),
    ("p", "Android-приложения написаны на Kotlin с Jetpack Compose {compose2026} и Room. Их два: приложение "
          "кафедры ВТ и приложение РИТГ; они используют общий API, но различаются оформлением и сценариями "
          "входа. Вопросы берутся с сервера, генерация запускается администратором, а баллы и комментарии "
          "приходят из ответа сервера."),
    ("p", "iOS-приложение написано на SwiftUI {swiftui} и собирается в двух схемах — ВТ и РИТГ. Оно "
          "повторяет основной сценарий: вход, предметы, попытка, статистика, админ-панель; материалы "
          "скачиваются через API, журнал диалога восстанавливается при возврате."),
    ("p", "Для публикации подготовлены признаки готовности: подпись release-сборки, AAB, правила сокращения "
          "кода, иконки, удаление аккаунта, обоснование доступа к микрофону, манифест конфиденциальности и "
          "декларация об использовании шифрования. В release разрешён только HTTPS; HTTP допускается лишь в "
          "отладочной сборке."),

    ("h3", "3.3 Синхронизация и офлайн-режим"),
    ("p", "Источник истины — сервер. Клиенты кэшируют предметы, вопросы и попытки, чтобы работать при слабой "
          "связи, а после восстановления отправляют изменения. Каждая операция идемпотентна: повторная "
          "отправка ответа или завершения не создаёт дубликатов. Различия клиентов приведены в таблице 1."),
    ("p", "При конфликте версий приоритет имеет сервер: клиент получает актуальные баллы и статус и "
          "обновляет кэш. Ошибки сети не блокируют интерфейс — ответ сохраняется локально и отправляется "
          "повторно, а при повторной отправке сервер распознаёт уже принятый ответ по идентификатору."),
    ("tablecaption", "Таблица 1 – Функциональность клиентских приложений"),
    ("table", [
        ["Функция", "Веб", "Android", "iOS"],
        ["Экзаменационная попытка", "да", "да", "да"],
        ["Админ-панель", "да", "да", "да"],
        ["Голосовой ввод и озвучивание", "да", "нет", "нет"],
        ["Работа без сети", "кэш", "офлайн-снимок", "кэш"],
        ["Публикация", "—", "RuStore, Google Play", "App Store"],
    ]),

    ("h2", "4 Развёртывание и проверка"),
    ("h3", "4.1 Docker-контур"),
    ("p", "Платформа разворачивается через Docker Compose: PostgreSQL, backend, веб-сервер Nuxt, ai-agent и "
          "почтовый сервис для писем {compose}. Production-надстройка добавляет Caddy с автоматическим HTTPS. "
          "Секреты передаются переменными окружения, ключ приложения генерируется один раз и сохраняется в "
          "томе, миграции и начальное заполнение выполняются при старте {composeprod}."),
    ("p", "Локальная модель и GPU не нужны: вычисления выполняет облачный провайдер, поэтому достаточно "
          "4–8 vCPU и 8–16 ГБ памяти. Проверки работоспособности контейнеров и журналы упрощают диагностику; "
          "обновление сводится к пересборке и повторному запуску."),

    ("h3", "4.2 Методика проверки"),
    ("p", "Проверка включает три уровня. Модульные и функциональные тесты сервера покрывают роли, лимиты "
          "попыток, окно доступа, подсчёт баллов и защиту от чужих попыток. Тесты клиентов проверяют разбор "
          "ответов API и отображение оценок. Сквозной сценарий выполняется на реальном контуре с облачной "
          "моделью: загрузка материала, генерация вопросов, старт попытки, ответ, проверка и завершение."),
    ("p", "Критерии: все тесты проходят; вопрос генерируется по материалу и сохраняется в банке; ответ "
          "студента получает балл от модели; итог попытки совпадает с суммой баллов; при недоступности модели "
          "ответ не теряется."),

    ("h3", "4.3 Результаты проверки"),
    ("p", "Серверные тесты — 102 теста и 597 проверок; тесты Android — 48 и 22; сборка веб-кабинета и обоих "
          "Android-приложений проходит. Сквозной сценарий на реальном облачном провайдере дал вопрос по "
          "фрагменту, балл за ответ 0,67 и завершённую попытку с процентом 67. Сводка приведена в таблице 2."),
    ("tablecaption", "Таблица 2 – Результаты проверки"),
    ("table", [
        ["Проверка", "Инструмент", "Результат"],
        ["Серверные тесты", "PHPUnit", "102 теста, 597 проверок"],
        ["Тесты Android ВТ", "JUnit", "48 тестов"],
        ["Тесты Android РИТГ", "JUnit", "22 теста"],
        ["Сборка веб-кабинета", "Nuxt build", "успешно"],
        ["Сквозной сценарий", "backend + ai-agent + облако", "вопрос, балл 0,67, итог 67 %"],
    ]),
    ("p", "Ограничения: развёртывание проверено на локальном контуре, но не на боевом сервере и не на "
          "PostgreSQL в промышленной конфигурации; iOS-приложение не собиралось из-за отсутствия macOS; "
          "публикация в магазинах и документы о персональных данных остаются следующим этапом."),

    ("h1", "Заключение"),
    ("p", "Предложена архитектура платформы автоматизированной оценки знаний, в которой сервер хранит "
          "предметы, материалы, вопросы и попытки, а веб-кабинет и мобильные приложения работают с одним API. "
          "Экзаменационный поток вынесен на сервер: билет формируется из банка вопросов, прогресс и пропуски "
          "фиксируются, сроки и лимиты проверяются при каждом действии, а итог пересчитывается по ответам, "
          "а не по данным клиента."),
    ("p", "Облачная модель встроена в два места — генерацию вопросов по материалу и проверку свободных "
          "ответов. Промпты и версии хранятся в базе, ответы модели проверяются по формальным признакам, а "
          "балл вычисляется по ключевым пунктам, поэтому решение остаётся объяснимым. При недоступности "
          "модели ответ не теряется: он либо оценивается резервным способом, либо помечается как требующий "
          "проверки."),
    ("p", "Дальнейшая работа включает нагрузочное тестирование на PostgreSQL, публикацию приложений в "
          "магазинах, подготовку документов о персональных данных и расширение аналитики: сравнение "
          "результатов по темам, контроль качества генерации и оценку трудозатрат преподавателя."),
]

HEADINGS = [
    (1, "Введение"),
    (1, "Основная часть"),
    (2, "1 Постановка задачи и выбор подхода"),
    (3, "1.1 Требования к платформе"),
    (3, "1.2 Единый сервер и клиентские приложения"),
    (2, "2 Серверная часть и модель данных"),
    (3, "2.1 Роли и разграничение доступа"),
    (3, "2.2 Экзаменационный поток"),
    (3, "2.3 Облачная модель: генерация и проверка"),
    (2, "3 Клиентские приложения"),
    (3, "3.1 Веб-кабинет"),
    (3, "3.2 Мобильные приложения"),
    (3, "3.3 Синхронизация и офлайн-режим"),
    (2, "4 Развёртывание и проверка"),
    (3, "4.1 Docker-контур"),
    (3, "4.2 Методика проверки"),
    (3, "4.3 Результаты проверки"),
    (1, "Заключение"),
    (1, "Список литературы"),
]


# --------------------------------------------------------------------------
# Вспомогательные функции оформления
# --------------------------------------------------------------------------
def set_run_font(run, size: int = BODY, bold: bool = False) -> None:
    run.font.name = FONT
    run.font.size = Pt(size)
    run.bold = bold
    rpr = run._element.get_or_add_rPr()
    rfonts = rpr.find(qn("w:rFonts"))
    if rfonts is None:
        rfonts = OxmlElement("w:rFonts")
        rpr.append(rfonts)
    for attr in ("w:ascii", "w:hAnsi", "w:cs", "w:eastAsia"):
        rfonts.set(qn(attr), FONT)


def style_font(style, size=BODY, bold=False) -> None:
    style.font.name = FONT
    style.font.size = Pt(size)
    style.font.bold = bold
    style.font.color.rgb = RGBColor(0, 0, 0)
    rpr = style.element.get_or_add_rPr()
    rfonts = rpr.find(qn("w:rFonts"))
    if rfonts is None:
        rfonts = OxmlElement("w:rFonts")
        rpr.append(rfonts)
    for attr in ("w:ascii", "w:hAnsi", "w:cs", "w:eastAsia"):
        rfonts.set(qn(attr), FONT)


def body_paragraph(doc: Document, text: str) -> None:
    p = doc.add_paragraph(style="ResearchBody")
    run = p.add_run(text)
    set_run_font(run, BODY)


def caption(doc: Document, text: str, align=WD_ALIGN_PARAGRAPH.CENTER, before=6, after=8, size=BODY, keep_next=False) -> None:
    p = doc.add_paragraph()
    p.alignment = align
    p.paragraph_format.first_line_indent = Cm(0)
    p.paragraph_format.space_before = Pt(before)
    p.paragraph_format.space_after = Pt(after)
    p.paragraph_format.line_spacing = 1.0
    p.paragraph_format.keep_with_next = keep_next
    run = p.add_run(text)
    set_run_font(run, size)


def add_page_field(paragraph) -> None:
    run = paragraph.add_run()
    set_run_font(run, SMALL)
    begin = OxmlElement("w:fldChar")
    begin.set(qn("w:fldCharType"), "begin")
    instr = OxmlElement("w:instrText")
    instr.set(qn("xml:space"), "preserve")
    instr.text = " PAGE "
    end = OxmlElement("w:fldChar")
    end.set(qn("w:fldCharType"), "end")
    run._r.append(begin)
    run._r.append(instr)
    run._r.append(end)


def make_table(doc: Document, rows: list[list[str]]) -> None:
    table = doc.add_table(rows=len(rows), cols=len(rows[0]))
    table.style = "Table Grid"
    table.alignment = WD_TABLE_ALIGNMENT.CENTER
    table.autofit = True

    widths = None
    if len(rows[0]) == 4:
        widths = [Cm(6.4), Cm(3.4), Cm(3.6), Cm(3.6)]
    elif len(rows[0]) == 3:
        widths = [Cm(5.6), Cm(5.4), Cm(6.0)]

    for row in table.rows:
        tr_pr = row._tr.get_or_add_trPr()
        cant_split = OxmlElement("w:cantSplit")
        tr_pr.append(cant_split)

    for r, row in enumerate(rows):
        for c, value in enumerate(row):
            cell = table.cell(r, c)
            cell.text = ""
            p = cell.paragraphs[0]
            p.alignment = WD_ALIGN_PARAGRAPH.LEFT
            p.paragraph_format.first_line_indent = Cm(0)
            p.paragraph_format.space_before = Pt(2)
            p.paragraph_format.space_after = Pt(2)
            p.paragraph_format.line_spacing = 1.0
            run = p.add_run(value)
            set_run_font(run, SMALL, bold=(r == 0))
            if r < len(rows) - 1:
                p.paragraph_format.keep_with_next = True
            if widths:
                cell.width = widths[c]

    p = doc.add_paragraph()
    p.paragraph_format.space_after = Pt(0)
    p.paragraph_format.line_spacing = 1.0
    p.add_run("")


def numbering(text: str, mapping: dict[str, int]) -> str:
    def repl(match: re.Match) -> str:
        key = match.group(1)
        return f"[{mapping.get(key, 1)}]"

    return re.sub(r"\{([a-z0-9_]+)\}", repl, text)


def build(out_path: Path, pages: dict[str, int]) -> None:
    doc = Document()

    # ---- страница и поля ---------------------------------------------------
    section = doc.sections[0]
    section.page_width = Cm(21)
    section.page_height = Cm(29.7)
    for attr in ("left_margin", "right_margin", "top_margin", "bottom_margin"):
        setattr(section, attr, Cm(2))
    section.footer_distance = Cm(1)
    section.header_distance = Cm(0)

    # ---- базовые стили -----------------------------------------------------
    normal = doc.styles["Normal"]
    style_font(normal, BODY)
    normal.paragraph_format.line_spacing = 1.5
    normal.paragraph_format.space_after = Pt(0)

    body = doc.styles.add_style("ResearchBody", 1)
    body.base_style = normal
    style_font(body, BODY)
    body.paragraph_format.alignment = WD_ALIGN_PARAGRAPH.JUSTIFY
    body.paragraph_format.first_line_indent = Cm(1.25)
    body.paragraph_format.line_spacing = 1.5
    body.paragraph_format.space_after = Pt(3)

    h1 = doc.styles["Heading 1"]
    style_font(h1, BODY, bold=True)
    h1.paragraph_format.alignment = WD_ALIGN_PARAGRAPH.CENTER
    h1.paragraph_format.line_spacing = 1.15
    h1.paragraph_format.space_before = Pt(10)
    h1.paragraph_format.space_after = Pt(10)
    h1.paragraph_format.keep_with_next = True
    h1.paragraph_format.first_line_indent = Cm(0)

    h2 = doc.styles["Heading 2"]
    style_font(h2, BODY, bold=True)
    h2.paragraph_format.alignment = WD_ALIGN_PARAGRAPH.LEFT
    h2.paragraph_format.line_spacing = 1.2
    h2.paragraph_format.space_before = Pt(10)
    h2.paragraph_format.space_after = Pt(6)
    h2.paragraph_format.keep_with_next = True
    h2.paragraph_format.first_line_indent = Cm(0)

    h3 = doc.styles["Heading 3"]
    style_font(h3, BODY, bold=True)
    h3.paragraph_format.alignment = WD_ALIGN_PARAGRAPH.LEFT
    h3.paragraph_format.line_spacing = 1.2
    h3.paragraph_format.space_before = Pt(8)
    h3.paragraph_format.space_after = Pt(4)
    h3.paragraph_format.keep_with_next = True
    h3.paragraph_format.first_line_indent = Cm(0)

    # ---- колонтитул с номером страницы ------------------------------------
    footer_p = section.footer.paragraphs[0]
    footer_p.alignment = WD_ALIGN_PARAGRAPH.CENTER
    footer_p.paragraph_format.first_line_indent = Cm(0)
    add_page_field(footer_p)

    # ---- титульная часть ---------------------------------------------------
    cover = [
        "Открытый конкурс на лучшую работу студентов",
        "по естественным, техническим и гуманитарным наукам",
        "",
        "Девиз: Доверяй, но проверяй",
        "Тема: Единая платформа автоматизированной оценки знаний "
        "с облачной языковой моделью для веб- и мобильных клиентов",
        "Раздел (полное название): Информационные технологии и вычислительная техника",
    ]
    for line in cover:
        p = doc.add_paragraph()
        p.alignment = WD_ALIGN_PARAGRAPH.CENTER
        p.paragraph_format.first_line_indent = Cm(0)
        p.paragraph_format.line_spacing = 1.0
        p.paragraph_format.space_after = Pt(0)
        run = p.add_run(line)
        set_run_font(run, SMALL)

    for _ in range(6):
        p = doc.add_paragraph()
        p.paragraph_format.space_after = Pt(0)

    # ---- нумерация ссылок в порядке первого упоминания --------------------
    order: list[str] = []
    for kind, payload in CONTENT:
        if kind != "p":
            continue
        for key in re.findall(r"\{([a-z0-9_]+)\}", payload):
            if key not in order:
                order.append(key)
    mapping = {key: i + 1 for i, key in enumerate(order)}

    # ---- основной текст ----------------------------------------------------
    prev_pagebreak = False

    for kind, payload in CONTENT:
        if kind == "h1":
            if not prev_pagebreak:
                doc.add_page_break()
            p = doc.add_paragraph(payload, style="Heading 1")
            for run in p.runs:
                set_run_font(run, BODY, bold=True)
            prev_pagebreak = False
        elif kind == "pagebreak":
            doc.add_page_break()
            prev_pagebreak = True
        elif kind == "h2":
            p = doc.add_paragraph(payload, style="Heading 2")
            for run in p.runs:
                set_run_font(run, BODY, bold=True)
        elif kind == "h3":
            p = doc.add_paragraph(payload, style="Heading 3")
            for run in p.runs:
                set_run_font(run, BODY, bold=True)
        elif kind == "p":
            body_paragraph(doc, numbering(payload, mapping))
        elif kind == "contents":
            p = doc.add_paragraph()
            p.alignment = WD_ALIGN_PARAGRAPH.CENTER
            p.paragraph_format.first_line_indent = Cm(0)
            p.paragraph_format.space_before = Pt(0)
            p.paragraph_format.space_after = Pt(13)
            run = p.add_run("Содержание")
            set_run_font(run, BODY, bold=True)
            for level, title in HEADINGS:
                tp = doc.add_paragraph()
                tp.paragraph_format.first_line_indent = Cm(0)
                tp.paragraph_format.left_indent = Cm(0.75 * (level - 1))
                tp.paragraph_format.line_spacing = 1.5
                tp.paragraph_format.space_after = Pt(0)
                tp.paragraph_format.tab_stops.add_tab_stop(
                    Cm(17), WD_TAB_ALIGNMENT.RIGHT, WD_TAB_LEADER.DOTS
                )
                run = tp.add_run(f"{title}\t{pages.get(title, 0)}")
                set_run_font(run, BODY)
        elif kind == "figure":
            fig_name, fig_caption = payload
            fig = Path(__file__).resolve().parent / "figures" / fig_name
            p = doc.add_paragraph()
            p.alignment = WD_ALIGN_PARAGRAPH.CENTER
            p.paragraph_format.first_line_indent = Cm(0)
            p.paragraph_format.space_before = Pt(6)
            p.paragraph_format.space_after = Pt(8)
            p.paragraph_format.keep_together = True
            run = p.add_run()
            run.add_picture(str(fig), width=Cm(15.5))
            run.add_break(WD_BREAK.LINE)
            cap_run = p.add_run(fig_caption)
            set_run_font(cap_run, BODY)
        elif kind == "caption":
            caption(doc, payload)
        elif kind == "tablecaption":
            caption(doc, payload, align=WD_ALIGN_PARAGRAPH.LEFT, before=8, after=4, keep_next=True)
        elif kind == "table":
            make_table(doc, payload)

    # ---- список литературы -------------------------------------------------
    doc.add_page_break()
    p = doc.add_paragraph("Список литературы", style="Heading 1")
    for run in p.runs:
        set_run_font(run, BODY, bold=True)

    for key in order:
        rp = doc.add_paragraph()
        rp.alignment = WD_ALIGN_PARAGRAPH.LEFT
        rp.paragraph_format.left_indent = Cm(0.55)
        rp.paragraph_format.first_line_indent = Cm(-0.55)
        rp.paragraph_format.line_spacing = 1.2
        rp.paragraph_format.space_after = Pt(5)
        run = rp.add_run(f"{mapping[key]}. {REFS[key]}")
        set_run_font(run, SMALL)

    doc.save(out_path)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", required=True)
    parser.add_argument("--pages", default=None)
    args = parser.parse_args()

    pages: dict[str, int] = {}
    if args.pages and Path(args.pages).exists():
        pages = json.loads(Path(args.pages).read_text(encoding="utf-8"))

    out = Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    build(out, pages)
    print(f"written: {out}")


if __name__ == "__main__":
    main()
