# 公告页测试样本来源

这七个文件是**线上真实页面**的原样快照（上海、惠州两篇抓取于 2026-12-15，其余 2026-12-14），不是手写 HTML。解析器的用例直接吃它们，
所以模板一改（运营换编辑器、加新图床），测试会失败而不是线上悄悄渲染成空白卡片。

抓取方式（2026-12-14）：

```bash
curl -sS -o <name>.html \
  -A 'Mozilla/5.0 (Linux; Android 13) Mobile MicroMessenger/8.0' \
  -e 'https://web.chelaile.net.cn/customer_ch5/' \
  'https://www.chelaile.net.cn/nt4web/202612/<hash>.html?showShareEntrance=1'
```

| 文件 | 城市 | cityId | 体裁 | sha256（前 16 位） |
| :--- | :--- | :--- | :--- | :--- |
| `xian-017f551f.html` | 西安 | 076 | 纯 `<p>` + 「一、二、三」伪标题 + 3 张线路图 | `7c15d6f262550c68` |
| `beijing-fbb4c571.html` | 北京 | 027 | `<p><div class="chelaile2022">` + 1 段正文 + 来源行 | `3c3e583daa7c2e1b` |
| `beijing-f94ac76e.html` | 北京 | 027 | 同上，「平1路等2条线路调整」 | `d13b300df02ac80c` |
| `urumqi-3f5f5c1f.html` | 乌鲁木齐 | 001 | 1 段正文（降雪临时停运），无来源行 | `f9d96769c005b5f4` |
| `urumqi-ec0ee83f.html` | 乌鲁木齐 | 001 | 135 编辑器多层 `<section>`，无日期 div | `2e70416e146cecf0` |
| `shanghai-483d7e69.html` | 上海 | —（列表接口取到） | 正文 4 段 + 2 列 × 18 行 `<table>`（轨道交通站点 ↔ 对应墓园）+ 后 5 段，来源「上海交通」 | `34b05ce4d2ac5a68` |
| `huizhou-666b.html` | 惠州（惠阳） | —（列表接口取到） | `<section>` 包 h1 + 两张无 `<th>` 的 `<table>`：上行 51 站 ↔ 下行 50 站（单元格内几十个 `<p>`）、一行两格的刷卡提示表；2 张 http 线路图（正文里验证明文升级） | `91e55ca0667e95fe` |

完整校验：`sha256sum *.html`（在 resources/chelaile 下执行）。

## 关于 cityId，有一处必须记住的坑

车来了的 `cityId` 是**自建编号**，不是国标 adcode，也不是电话区号：

| cityId | 城市 | 备注 |
| :--- | :--- | :--- |
| `027` | 北京 | `p_s`（区号）是 `010` |
| `001` | 乌鲁木齐 | **不是北京** |
| `076` | 西安 | |
| `010` | 郑州 | 看起来像北京区号，实际是郑州 |

`notice/list.action` 只认数字 `cityId`；单独传 `cityName=北京` 会返回
`{"status":"99999","errmsg":"服务器异常，请稍后再试"}`。规则里由 `defaultRequest`
统一注入 `cityId={{city.cityId}}`，端点内不要再写 `cityName`。

来源：`https://web.chelaile.net.cn/api/goocity/city/moreCities?s=h5&v=9.1.2&vc=1&sign=1&userId=&h5Id=&src=app`
返回 508 个城市，可直接反查 cityId。
