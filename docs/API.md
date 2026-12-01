# مستند API سرور JVL.PLATFORM

همهٔ مسیرها دقیقاً همان‌هایی هستند که `index.html` صدا می‌زند.
مسیرهای محافظت‌شده هدر `Authorization: Bearer <token>` می‌خواهند و در صورت توکن
نامعتبر `401` برمی‌گردانند (کلاینت با دیدن ۴۰۱ خودش لاگ‌اوت می‌کند).

> **دو پیاده‌سازی، یک قرارداد.** همین جدول را `server/routes/*.js` با Express و
> `static/js/mqtt-backend.js` روی MQTT پیاده‌سازی می‌کنند؛ `index.html` فرقشان را
> نمی‌فهمد. برای جزئیات حالت MQTT (نقشهٔ تاپیک‌ها، حضور با Last Will، محدودیت‌ها)
> به **[docs/MQTT.md](MQTT.md)** برو.

- مهر زمانی همه‌جا رشتهٔ محلی `YYYY-MM-DD HH:MM:SS` است.
- مسیرهای `POST` که فایل می‌گیرند `multipart/form-data` هستند؛ بقیهٔ `POST`ها `application/json`.
- پاسخ خطا همیشه `{ "success": false, "message": "…" }` است.

## ۱. عمومی (بدون توکن)

| مسیر | توضیح |
|---|---|
| `GET /` | خودِ `index.html` |
| `GET /<هرچیز غیر از /api>` | همان `index.html` (کلاینت تک‌صفحه‌ای) |
| `GET /api/app_info` | `{name, version, node, limits, story_ttl_hours, urls}` — برای تشخیص کش بودن نسخهٔ قدیمی صفحه |
| `GET /api/health` | `{ok, version}` |
| `GET /static/js/socket.io.min.js` | کلاینت Socket.IO از `node_modules` |
| `GET /static/fonts/:file` | فونت وزیرمتن (فقط `*.woff`/`*.woff2`) |
| `GET /files/:kind/:name` | فایل‌های آپلودشده؛ `kind` یکی از `chat | posts | stories | profiles`. با پشتیبانی `Range` برای پخش ویدیو |

## ۲. احراز هویت

| مسیر | بدنه | پاسخ |
|---|---|---|
| `POST /register` | `{username, password}` | `{success, message, user}` — اولین کاربر `role: "admin"` می‌شود |
| `POST /login` | `{username, password}` | `{success, user, token}` یا `401` |

## ۳. کاربران، پروفایل، فالو، اعلان

| مسیر | بدنه | پاسخ |
|---|---|---|
| `GET /users` | — | `[user]` با `is_online` زنده |
| `GET /unread_counts/:me` | — | `{"3": 2}` — پیام‌های خوانده‌نشده به تفکیک فرستنده |
| `GET /user_profile/:me/:uid` | — | پروفایل + `posts_count`, `followers`, `following_count`, `is_following`, `is_online` |
| `POST /follow/:uid` | `{user_id}` | `{success, following}` |
| `GET /notifications/:uid` | — | `{unread, items:[notification]}` |
| `POST /notifications_read/:uid` | — | `{success}` |
| `POST /update_profile` | `full_name`, `bio`, `avatar`(فایل) | `{success, user}` |
| `POST /change_password` | `{old_password, new_password}` | `{success, message}` |

## ۴. چت

| مسیر | بدنه | پاسخ |
|---|---|---|
| `GET /messages/:me/:peer` | — | `[message]` صعودی بر اساس زمان |
| `GET /group_messages/:gid` | — | `[message]` — همزمان پیام‌های گروه برای درخواست‌دهنده خوانده‌شده علامت می‌خورد |
| `POST /send_message` | `content` یا `file`، به‌همراه `receiver_id` **یا** `group_id`، و `reply_to_id` اختیاری | `{success, message}` |
| `POST /seen_messages/:sender` | `{me}` | `{success, updated}` |
| `POST /pin_message/:mid` | `{user_id}` | `{success, pinned}` — در هر گفتگو فقط یک پیام سنجاق‌شده |
| `POST /edit_message` | `{message_id, user_id, content}` | `{success, message}` — فقط نویسنده (یا مدیر) |
| `DELETE /delete_message/:mid?uid=` | — | `{success}` |
| `POST /forward_message` | `{message_id, targets:[{type:"user"\|"group", id}]}` | `{success, sent}` — فایل هم کپی می‌شود تا با حذف پیام اصلی لینک مقصدها نشکند |

## ۵. گروه‌ها

| مسیر | بدنه | پاسخ |
|---|---|---|
| `GET /my_groups` | — | `[group]` با `members_count`, `unread`, `last_content`, `last_file`, `is_public` |
| `POST /create_group` | `{name, members:[uid], is_public?}` | `{success, message, group_id}` |
| `POST /set_phone` | `{phone}` | `{success}` — فقط هش ذخیره می‌شود؛ اگر شماره مالِ حساب دیگری باشد `409` |
| `POST /phone_hash` | `{phone}` | `{hash}` — برای گره‌زدن نامِ دفترچه تلفن به کاربرِ پیدا‌شده |
| `POST /contacts_lookup` | `{hashes:[…]}` | `{matches:[{hash,id,username,full_name,avatar,is_online}], checked}` — هش یا شمارهٔ خام، حداکثر ۲۰۰۰ مورد؛ شمارهٔ خود کاربر فیلتر می‌شود |
| `GET /public_groups` | `?q=` اختیاری | `[group]` — فقط `is_public=1`؛ با `members_count` و `joined`. جست‌وجو زیررشتهٔ نام است، بدون حساسیت به بزرگی حرف. پرعضوترها اول، حداکثر ۳۰ مورد |
| `POST /group_join/:gid` | — | `{success, message}` — فقط گروه عمومی؛ عضو تکراری `success:false`، گروه خصوصی `403`، ناموجود `404` |
| `GET /group_info/:gid` | — | `{success, group:{…, is_public}, members:[{…user, role}]}` |
| `POST /group_add_member/:gid` | `{user_id}` | `{success}` — فقط مالک یا مدیر |
| `POST /group_remove_member/:gid` | `{user_id}` | `{success}` — مالک برای دیگران، هر عضو برای خودش |
| `DELETE /group_delete/:gid` | — | `{success}` — مالک یا مدیر |

## ۶. اکسپلور (پست و استوری)

| مسیر | بدنه | پاسخ |
|---|---|---|
| `GET /posts` | — | `[post]` نزولی، با شمارش‌ها و `liked_by_me`/`followed_by_me` |
| `POST /create_post` | `content` و/یا `file` | `{success, post}` |
| `POST /like_post/:pid` | `{user_id}` | `{success, liked, likes_count}` — کلید قطع/وصل |
| `POST /view_post/:pid` | `{user_id}` | `{success, views}` |
| `GET /post_comments/:pid` | — | `[comment]` |
| `POST /comment_post/:pid` | `{user_id, content}` | `{success, comment_id, comments_count}` |
| `GET /history/:uid` | — | پست‌هایی که کاربر دیده (تاریخچهٔ تماشا) |
| `GET /stories` | — | `[story]` فعال (منقضی‌شده‌ها خودکار پاک می‌شوند) |
| `POST /create_story` | `file` (عکس یا ویدیو) | `{success, story_id, expires_at}` |
| `POST /view_story/:sid` | `{user_id}` | `{success}` |
| `GET /story_views/:sid` | — | `{success, viewers:[user]}` — فقط صاحب استوری یا مدیر |

## ۷. سرورهای بازی LAN

| مسیر | بدنه | پاسخ |
|---|---|---|
| `GET /lan_hosts` | — | `[lan_host]` |
| `POST /create_lan_host` | `{game_name, ip_address, port, description}` | `{success, id}` — IP یا نام میزبان اعتبارسنجی می‌شود |
| `DELETE /delete_lan_host/:id` | — | `{success}` — سازنده یا مدیر |

## رویدادها

| مسیر | ورودی | خروجی |
|---|---|---|
| `POST /create_event` | `{title, starts_at, place?, description?, is_public?}` | `{success, event}` — `starts_at` هم `yyyy-MM-ddTHH:mm` و هم `yyyy-MM-dd HH:mm:ss` را می‌پذیرد و به قالب دوم نرمال می‌شود |
| `GET /events` | — | `[event]` — آینده اول، گذشته ته فهرست؛ رویداد خصوصی فقط برای میزبان |
| `GET /event/:id` | — | `event` یا ۴۰۴/۴۰۳ |
| `GET /event_rsvps/:id` | — | `[user + rsvp + rsvp_at]` |
| `POST /event_rsvp/:id` | `{status: "going"\|"maybe"\|""}` | `{success, event}` — رشتهٔ خالی یعنی انصراف و ردیف **پاک** می‌شود، نه «نمی‌آیم»؛ رویدادِ گذشته ۴۰۰ می‌دهد |
| `DELETE /event/:id` | — | `{success}` — فقط میزبان یا مدیر؛ پاسخ‌ها هم با آن پاک می‌شوند |

شکل `event`:

```
{ id, title, description, place, starts_at, host_id, host_name, is_public,
  created_at, going_count, maybe_count, my_rsvp, is_past }
```

> زمان‌ها **محلی و بدون منطقهٔ زمانی** هستند، مثل بقیهٔ پلتفرم. قاطی‌کردن دو
> قالب باعث می‌شد رویدادها بد مرتب شوند.

## نظرسنجی

یک نظرسنجی **یک پیام است** با `file_type: "poll"`، پس در همان گفتگو می‌افتد و
در همان فهرست پیام‌ها خوانده می‌شود. دو جدولِ `polls` و `poll_votes` فقط
گزینه‌ها و رأی‌ها را نگه می‌دارند.

| مسیر | ورودی | خروجی |
|---|---|---|
| `POST /create_poll` | `{question, options[], group_id?\|receiver_id?, multi?}` | `{success, message, poll}` — `options` بین ۲ تا ۱۰، یکتا و ناتهی؛ `multi` یعنی هرکس چند گزینه |
| `GET /poll/:id` | — | `{success, poll}` یا ۴۰۴ |
| `POST /poll_vote/:id` | `{option}` | `{success, poll}` — دوبار زدن روی همان گزینه **رأی را پس می‌گیرد**؛ بسته‌شده ۴۰۰ می‌دهد |
| `POST /close_poll/:id` | — | `{success, poll}` — فقط سازنده، وگرنه ۴۰۳ |

شکل `poll`:

```
{ id, question, options[], counts[], total, voters, multi, closed,
  creator_id, created_at, my_votes[] }
```

- `total` شمار **رأی** است و `voters` شمار **نفر**. در نظرسنجی چندگانه
  `total > voters` درست است و جمع درصدها بالای ۱۰۰ می‌شود.
- در فهرست پیام‌ها (`GET /messages/…` و `GET /group_messages/…`) فیلد `poll`
  به همان پیام چسبیده است.
- رویداد سوکت: `poll_updated` با `{message_id, poll}` — هم برای رأی تازه و هم
  برای بسته‌شدن. رویدادِ جدا برای بستن وجود ندارد.

> گزینه‌ها **تغییرناپذیر**اند. رأی با شمارهٔ گزینه ثبت می‌شود و این فقط به
> همان دلیل پایدار است.

## تاریخچهٔ تماس

تماس WebRTC بین دو مرورگر است و سرور فقط سیگنال را می‌رساند، پس نتیجه را
**کلاینت** ثبت می‌کند. همین مسیر در حالت MQTT (بدون سرور) هم کار می‌کند.

| مسیر | ورودی | خروجی |
|---|---|---|
| `POST /log_call` | `{peer_id, kind?, status?, duration_sec?}` | `{success, call}` |
| `GET /call_history` | `?peer=&limit=` | `[call]` — تازه‌ترین اول؛ `limit` حداکثر ۲۰۰ |
| `DELETE /call_history/:id` | — | `{success}` — فقط ردیفِ خودم، وگرنه ۴۰۳ |
| `DELETE /call_history` | — | `{success, deleted}` — فقط ردیف‌های من |

شکل `call`:

```
{ id, viewer_id, peer_id, direction: "in"|"out", kind: "audio"|"video",
  status, duration_sec, created_at, peer_name, peer_username, peer_avatar }
```

**فقط تماس‌گیرنده ثبت می‌کند** — وگرنه هر تماس دو بار می‌افتد. تماس‌گیرنده
همهٔ نتیجه‌ها را می‌بیند: پذیرفته شد، رد شد، مشغول بود، یا پاسخی نیامد. تنها
حالتِ ثبت‌نشده این است که تماس‌گیرنده بدون پایان دادن تماس صفحه را ببندد.

**ولی برای هر تماس دو ردیف نوشته می‌شود**، یکی به نام هر طرف (`viewer_id`).
دلیلش پاک‌کردن است: با یک ردیفِ مشترک، «پاک‌کردن تاریخچهٔ من» دادهٔ طرف مقابل
را هم می‌برد.

`status` یکی از این شش است؛ هر مقدار ناشناخته `missed` می‌شود:

| مقدار | معنا |
|---|---|
| `missed` | پاسخی داده نشد — **از دیدِ گیرنده** |
| `cancelled` | همان، ولی **از دیدِ کسی که زنگ زده** |
| `answered` | وصل شد |
| `rejected` | طرف مقابل رد کرد |
| `busy` | طرف مقابل در تماس دیگری بود |
| `failed` | اتصال برقرار نشد |

> `duration_sec` بالاتر از صفر، `status` را به `answered` تبدیل می‌کند حتی اگر
> کلاینت چیز دیگری فرستاده باشد — تماسی که وصل شده نمی‌تواند بی‌پاسخ باشد.
> سقف مدت ۲۴ ساعت است و منفی به صفر می‌چسبد.

## ۸. پنل مدیر (`/api/admin/*` — فقط `role: "admin"`)

| مسیر | پاسخ |
|---|---|
| `GET /api/admin/stats` | `{total_users, total_groups, total_messages, total_posts, total_likes, total_comments, total_follows, active_stories, online_now}` |
| `GET /api/admin/users` | `[user]` + `posts_count`, `messages_count`, `last_seen_at`, `banned`, `banned_reason`, `banned_at`, `last_ip` — این چهار فیلد فقط در همین مسیر می‌آیند، نه در `serializeUser` عمومی |
| `POST /api/admin/promote_user/:id` | `{success, user}` |
| `POST /api/admin/demote_user/:id` | `{success, user}` — تنزل خود مجاز نیست |
| `POST /api/admin/ban_user/:id` | `{reason?, ban_ip?=true, cidr?}` → `{success, message, user, banned_ip, ip_error, kicked}` — حساب و نشانی آخرین نشست با هم بسته می‌شوند؛ بنِ خود مجاز نیست |
| `POST /api/admin/unban_user/:id` | `{unban_ip?=false}` → `{success, message, user, unbanned_ip}` — بازگرداندن نشانی اختیاری است |
| `GET /api/admin/banned_ips` | `[{ip, reason, banned_by, banned_by_name, created_at}]` |
| `POST /api/admin/ban_ip` | `{ip, reason?}` → `{success, ip}` — `ip` تک‌نشانی یا CIDR است (`91.98.7.0/24`)؛ بستن `127.0.0.1`/`::1` رد می‌شود |
| `DELETE /api/admin/unban_ip/:ip` | `{success}` — اگر نشانی در فهرست نباشد ۴۰۴ |
| `DELETE /api/admin/delete_user/:id` | `{success}` — فایل‌ها هم پاک می‌شوند؛ حذف خود مجاز نیست |
| `DELETE /api/admin/delete_post/:id` | `{success}` |
| `DELETE /api/admin/clear_all_messages` | `{success, removed}` |

---

# شکل داده‌ها

```js
user        { id, username, full_name, bio, avatar, role: "user"|"admin", created_at, is_online }

> پاسخ هر مسیرِ بن‌شده `{success:false, banned:true, message}` با وضعیت **۴۰۳** است.
> این پاسخ قبل از هر مسیری برمی‌گردد — از جمله `/login` و `/register` — پس با حساب
> تازه نمی‌شود از بن رد شد.
message     { id, sender_id, sender_name, receiver_id, group_id, content,
              file_path, file_name, file_type: "image"|"video"|"audio"|"file",
              reply_to_id, reply_content, reply_file_name, reply_sender_name,
              pinned, forwarded, seen, edited_at, timestamp }
group       { id, name, creator_id, created_at, my_role, members_count, unread, last_content, last_file }
post        { id, user_id, full_name, username, avatar, content, file_path, file_name, file_type,
              views, timestamp, likes_count, comments_count, liked_by_me, followed_by_me }
comment     { id, user_id, full_name, username, avatar, content, timestamp }
story       { id, user_id, full_name, username, avatar, file_path, file_type, created_at, expires_at, viewed_by_me }
notification{ id, type: "like"|"comment"|"follow", post_id, actor_id, actor_name, is_read, timestamp }
lan_host    { id, user_id, full_name, username, game_name, ip_address, port, description, created_at }
```

مسیر فایل‌ها در پاسخ‌ها **فقط نام فایل** است و کلاینت خودش پیشوند می‌زند:
`/files/chat/<file_path>`، `/files/posts/…`، `/files/stories/…`، `/files/profiles/…`.

---

# رویدادهای Socket.IO

## کلاینت → سرور

| رویداد | داده | کار سرور |
|---|---|---|
| `join` | `{user_id}` | عضویت در اتاق `user:<id>`، ثبت حضور، انتشار `user_status` |
| `typing` | `{from, to, scope:"user"\|"group", name}` | رله به مخاطب (یا اعضای گروه جز فرستنده) |
| `join_voice` | `{room, user_id}` | عضویت در اتاق خام (`global_voice`) |
| `leave_voice` | `{room, user_id}` | خروج از اتاق |
| `voice_signal` | `{room, sender, signal:{sdp? candidate?}}` | رله به بقیهٔ اعضای اتاق |

## سرور → کلاینت

| رویداد | داده | چه زمانی |
|---|---|---|
| `new_message` | `message` | ارسال یا هدایت پیام، به همهٔ طرفین گفتگو |
| `user_status` | `{online:[id], at}` | وصل/قطع شدن هر کاربر |
| `groups_changed` | `{at}` | ساخت گروه یا تغییر اعضا |
| `message_updated` | `{message_id}` | ویرایش پیام |
| `message_deleted` | `{message_id}` یا `{all, by}` | حذف پیام یا پاک‌سازی کلی توسط مدیر |
| `messages_seen` | `{by, partner, count}` | خوانده‌شدن پیام‌ها |
| `messages_pin` | `{message_id, pinned}` | سنجاق/رفع سنجاق |
| `typing` | `{from, to, scope, name}` | رلهٔ «در حال نوشتن» |
| `notify` | `notification` | لایک/کامنت/فالو برای صاحب اثر |
| `post_like` | `{post_id, likes_count, liked, user_id}` | هر لایک (پخش سراسری) |
| `post_comment` | `{post_id, comments_count, user_id}` | ثبت نظر |
| `post_view` | `{post_id, views}` | ثبت بازدید ویدیو |
| `post_deleted` | `{post_id}` | حذف پست توسط مدیر — اکسپلورِ باز خودبه‌خود تازه می‌شود |
| `channel_post_added` | `{channel_id, post_id}` | پست تازهٔ کانال، فقط برای مشترک‌ها |
| `channel_comment_added` | `{channel_id, post_id}` | نظر تازهٔ کانال، فقط برای مشترک‌ها |
| `follow_update` | `{target_id, follower_id, following}` | تغییر وضعیت دنبال‌کردن |
| `voice_signal` | `{room, sender, signal}` | رلهٔ سیگنال WebRTC |
| `banned` | `{message, ip?}` | بن‌شدن حساب یا نشانی — بلافاصله بعدش اتصال قطع می‌شود و کلاینت نشست را پاک می‌کند |
| `events_changed` | `{at}` یا `{event_id, at}` | ساخت/حذف رویداد یا تغییر پاسخ‌ها |

> اتاق‌ها `user:<id>` و نام خام اتاق ویس هستند. رویدادهای مربوط به گروه به اتاق
> `user:` همهٔ اعضا فرستاده می‌شوند، چون کلاینت هرگز عضو اتاق گروه نمی‌شود.

## کانال‌ها

| مسیر | پاسخ |
|---|---|
| `POST /create_channel` | `{success, channel_id, channel}` — نام خالی/تکراری رد می‌شود |
| `GET /channels` | `[channel]` — عضو‌شده‌ها اول؛ هر کدام `subscribers`, `subscribed`, `posts`, `is_owner` |
| `GET /channel_info/:cid` | `channel` یا ۴۰۴ |
| `POST /channel_subscribe/:cid` | `{subscribed, subscribers}` — مالک نمی‌تواند عضویتش را لغو کند |
| `POST /channel_post/:cid` | `{post}` — فقط مالک/مدیر؛ غیرمالک ۴۰۳ |
| `GET /channel_posts/:cid` | `[post]` با `views`, `viewed_by_me`, `comments` |
| `POST /channel_view/:pid` | `{views}` — برای هر کاربر یک‌بار شمرده می‌شود |
| `POST /channel_comment/:pid` | `{comment}` |
| `GET /channel_comments/:pid` | `[comment]` |
| `DELETE /channel_delete/:cid` | فقط مالک/مدیر؛ بقیه ۴۰۳ |

## اعلان روی گوشی (Web Push)

| مسیر | پاسخ |
|---|---|
| `GET /push_public_key` | `{publicKey}` — بدون احراز هویت؛ کلید VAPID برای `pushManager.subscribe` |
| `POST /push_subscribe` | `{devices}` — بدنه: `{endpoint, p256dh, auth}` |
| `POST /push_unsubscribe` | `{removed, devices}` — بدنه: `{endpoint}` |

کلیدهای VAPID یک‌بار ساخته و در `data/vapid.json` (با مجوز ۰۶۰۰) نگه داشته می‌شوند؛
با `JVL_VAPID_PUBLIC` / `JVL_VAPID_PRIVATE` قابل بازنویسی‌اند. اشتراک‌های مرده
(۴۰۴/۴۱۰) هنگام ارسال پاک می‌شوند.

| رویداد سوکت | بار | توضیح |
|---|---|---|
| `call_offer` | `{to, callId, video, from, fromName}` | رلهٔ تماس + پوش اگر طرف آفلاین باشد |
| `call_accept` / `call_signal` / `call_reject` / `call_end` | `{to, callId, …, from, fromName}` | رلهٔ سیگنال WebRTC بین دو نفر |
