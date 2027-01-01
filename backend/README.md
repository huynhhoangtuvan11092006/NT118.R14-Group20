# BandUp IELTS · Tích hợp Writing trên Android

Ứng dụng gửi đề và bài viết đến **`POST /api/v1/ai/evaluate/writing`** dưới dạng JSON. Backend gọi Gemini và trả điểm, nhận xét cùng các câu cần sửa trong một phản hồi. Chỉ backend giữ API key. Writing không cần FFmpeg.

| Bạn muốn làm gì? | Bắt đầu ở đâu? |
|---|---|
| Đã có server của nhóm | Mở `/health` trên server đó, sau đó làm mục 2 và 3. |
| Chạy backend trên máy cá nhân | Làm từ mục 1. |
| Dựng màn hình khi chưa có API key | Dùng JSON mẫu ở mục 4 làm dữ liệu giả lập trong bản debug. |

## 1. Chạy backend lần đầu trên Windows

Cần Node.js từ 20.19, npm, Docker Desktop đang chạy và một khóa Gemini nếu muốn chấm thật. Mở PowerShell tại thư mục chứa `package.json`, `package-lock.json` và `docker-compose.yml` của backend. Nếu giải nén thành hai thư mục lồng nhau, chọn thư mục trong cùng.

```powershell
Get-Item package.json, package-lock.json, docker-compose.yml
node -v
docker compose version
if (!(Test-Path .env)) { Copy-Item .env.example .env }
node -e "for (const name of ['JWT_ACCESS_SECRET','JWT_REFRESH_SECRET']) console.log(name+'='+require('node:crypto').randomBytes(48).toString('base64url'))"
notepad .env
```

Nếu đang dùng chung backend đã cấu hình, giữ nguyên các khóa hiện có. Khi cài mới, thay hai dòng JWT trong `.env` bằng hai dòng vừa tạo, mỗi biến chỉ xuất hiện một lần. Điền khóa thật vào `GEMINI_API_KEY` trên máy cá nhân. Không đưa khóa vào Git, APK, ảnh chụp hay tin nhắn.

```dotenv
PORT=3000
GEMINI_API_KEY=
GEMINI_MODEL=gemini-3.5-flash-lite
GEMINI_TIMEOUT_MS=90000
AI_BASE_URL=
AI_API_KEY=
AI_MODEL=
```

Đây là các dòng cần kiểm tra khi gọi Gemini trực tiếp. Giữ các dòng cấu hình PostgreSQL trong file mẫu. Nếu đổi mật khẩu hoặc cổng, sửa cả `DATABASE_URL` cho khớp. Không cần cấu hình SMTP, Google Sign-In hay 9Router để thử Writing.

```powershell
npm ci
npm run db:generate
docker compose up -d db
docker compose ps
```

Đợi dịch vụ `db` báo `healthy`, sau đó chạy trên database phát triển của bạn.

```powershell
npm run db:deploy
npm run dev
```

Giữ cửa sổ này mở. Truy cập [Health](http://localhost:3000/health) trên máy tính. Kiểm tra `status = ok`, `database = connected` và `hasGeminiKey = true`. Cờ cuối chỉ xác nhận đã có giá trị cấu hình. Phải gửi một bài thật để xác nhận khóa dùng được.

Lần sau chỉ cần khởi động Docker Desktop, chạy `docker compose up -d db` và `npm run dev` khi database đã sẵn sàng. Sau khi sửa `.env`, dừng server bằng Ctrl+C rồi chạy lại.

## 2. Thử một bài trên Swagger trước khi mở Android Studio

1. Mở [Swagger](http://localhost:3000/docs). Với tài khoản mới, chọn **POST /auth/register → Try it out**, điền `fullName`, `email` và `password` từ 8 ký tự. Bấm **Execute**. Nếu gặp 409, dùng **POST /auth/login** với email và mật khẩu.
2. Sao chép giá trị `accessToken` trong phản hồi. Chọn **Authorize**, dán riêng token, bấm **Authorize → Close**. Không thêm tiền tố Bearer trong ô Swagger.
3. Mở **Writing AI → POST /ai/evaluate/writing → Try it out**. Dán JSON dưới đây rồi chọn **Execute**. Đường dẫn ngắn trên Swagger và đường dẫn có `/api/v1` trên Android dùng cùng handler.
4. Xem **Server response → Response body**. Khi nhận 200, kiểm tra `taskType`, `wordCount`, `estimatedBand` và bốn mục trong `criteria`. Mẫu có 60 từ và cố ý dùng “brother have” để thử giao diện sửa lỗi. Điểm và lời nhận xét có thể thay đổi.

```json
{
  "taskType": "TASK_2",
  "question": "Should schools teach children a second language from an early age? Give reasons for your answer.",
  "essay": "I believe schools should teach children a second language from an early age. My younger brother have learned English through songs and short stories. He now speaks to our cousins in Canada every weekend. These conversations give him a reason to practise outside the classroom. However, teachers should keep lessons short so that children still have enough time to play.",
  "targetBand": 7
}
```

**Xác thực hiện tại.** Route Writing dùng `optionalAuth`, vì vậy có thể nhận 200 khi không có JWT. Ứng dụng nên gửi token thật từ phiên đăng nhập. Dùng `GET /users/me` để kiểm tra phiên. Một lần chấm Writing thành công không chứng minh đăng nhập hợp lệ.

### Quy tắc gửi dữ liệu

| Trường | Kiểu | Quy tắc |
|---|---|---|
| `taskType` | String | Chính xác một trong `ACADEMIC_TASK_1`, `GENERAL_TASK_1`, `TASK_2`. |
| `question` | String | Đề bài, từ 10 đến 3.500 ký tự sau khi bỏ khoảng trắng hai đầu. |
| `essay` | String | Bài viết, từ 30 đến 14.000 ký tự sau khi bỏ khoảng trắng hai đầu. |
| `sourceMaterial` | String | Bắt buộc cho Academic Task 1. Nếu gửi, cần từ 20 đến 6.000 ký tự. Dùng mô tả bằng chữ kèm số liệu, đơn vị và mốc thời gian. |
| `targetBand` | Number | Tùy chọn, từ 4 đến 9. Gửi `7.5` dưới dạng số. |

Bỏ hẳn trường tùy chọn khi không có giá trị. Backend không chấp nhận `null` cho các trường trên. Không gửi ảnh biểu đồ hay multipart. Với General Task 1, dùng đề viết thư trong `question`. Với Academic Task 1, có thể thử mẫu sau.

```json
{
  "taskType": "ACADEMIC_TASK_1",
  "question": "Summarise the changes in the share of commuters using bicycles in two cities.",
  "sourceMaterial": "Share of commuters cycling to work. City A rose from 12% in 2015 to 24% in 2025. City B fell from 20% to 18% over the same period.",
  "essay": "The share of commuters who cycled to work doubled in City A between 2015 and 2025, rising from 12% to 24%. In contrast, City B recorded a slight decline from 20% to 18%. By the end of the period, cycling was more common in City A than in City B."
}
```

**Ba ngưỡng khác nhau.** Backend kiểm tra tối thiểu 30 ký tự. Màn hình Android hiện chặn bài dưới 40 từ. Từ 40 từ trở lên, người dùng có thể xác nhận nộp bài ngắn. Backend trả cảnh báo nếu bài dưới 150 từ cho Task 1 hoặc 250 từ cho Task 2.

## 3. Kết nối ứng dụng Android

Trong `utils/Constants.kt`, bản app hiện trỏ tới Render. Để thử server vừa khởi động, đổi `BASE_URL` trong bản debug, giữ dấu `/` cuối và chạy lại app. Không nối thêm `api/v1/` vì Retrofit đã khai báo phần này.

| Thiết bị | BASE_URL | Cách kiểm tra |
|---|---|---|
| Android Emulator của Android Studio | `http://10.0.2.2:3000/` | Mở `http://10.0.2.2:3000/health` trong trình duyệt giả lập. |
| Điện thoại kết nối USB | `http://127.0.0.1:8787/` | Bật USB debugging, chạy `adb devices` rồi `adb reverse tcp:8787 tcp:3000` trên PC. Mở `http://127.0.0.1:8787/health` trên điện thoại. |
| Điện thoại cùng Wi-Fi | `http://<IPv4-của-PC>:3000/` | Lấy IPv4 bằng `ipconfig`. Kiểm tra mạng riêng cho phép thiết bị kết nối cổng 3000. |

`localhost` trên điện thoại là chính điện thoại. Chỉ dùng HTTP để phát triển trong môi trường tin cậy. Khi đổi từ Render sang local, đăng nhập lại trên app bằng tài khoản của server local. Swagger và app không chia sẻ phiên đăng nhập.

### Các file Android đã có

Các đường dẫn dưới đây tính từ `app/src/main/java/com/example/ielts/`.

| File | Việc cần kiểm tra |
|---|---|
| `utils/Constants.kt` | Đúng server và cổng. |
| `data/remote/ApiClient.kt` | OkHttp hiện chờ đọc 60 giây. Khi thử với backend cấu hình 90 giây, có thể tăng `readTimeout` lên 120 giây. Kiểm tra cả interceptor chuyển sang cổng 8787 khi có lỗi mạng. |
| `data/remote/IeltsApiService.kt` | Dùng lại `evaluateWriting` với header Authorization và JSON body. |
| `data/remote/dto/WritingEvaluationDto.kt` | Chứa request, response, tiêu chí và câu sửa. |
| `ui/writing/WritingEditorActivity.kt` | `validateAndSubmitEssay()` kiểm tra số từ. `performAiEvaluation()` gửi bài và xử lý kết quả. |
| `ui/writing/WritingResultActivity.kt` | Hiển thị kết quả. Dùng nhãn tiêu chí từ server để hỗ trợ cả hai loại Task 1. |

Ví dụ gọi lại hàm Retrofit hiện có từ một coroutine sau khi đăng nhập. Biến `accessToken` chứa JWT gốc lấy từ backend, chưa có tiền tố. Dùng đề và bài viết ở mục 2 cho `questionText` và `essayText`.

```kotlin
val request = WritingEvaluationRequest(
    taskType = "TASK_2",
    question = questionText.trim(),
    essay = essayText.trim(),
    targetBand = 7.0
)
val response = ApiClient.apiService.evaluateWriting("Bearer $accessToken", request)
val result = response.body()
if (response.isSuccessful && result != null) {
    // Hiển thị result.estimatedBand và result.criteria.
    // Chỉ xóa nháp sau khi đã lưu kết quả thành công.
} else {
    // Đọc response.code() và response.errorBody()?.string() một lần.
    // Giữ bài viết để người dùng sửa hoặc gửi lại.
}
```

Khi tích hợp, chỉ tạo một tiền tố `Bearer`. Đoạn mã hiện có dùng `Bearer mock-token` nếu thiếu token. Không dùng giá trị này để xác nhận người dùng đã đăng nhập. Với Academic Task 1, kiểm tra `sourceMaterial` trước khi gọi. Việc dùng lại đề bài chung chung khi thiếu số liệu có thể khiến AI không đủ căn cứ chấm tính chính xác.

## 4. Dựng màn hình kết quả

Dưới đây là phản hồi HTTP 200 từ backend với Gemini mô phỏng cho bài Task 2 ở mục 2. Dùng mẫu này để kiểm tra giao diện khi chưa có khóa. Phản hồi là một object JSON trực tiếp, không bọc trong `data`.

```json
{
  "taskType": "TASK_2",
  "criterion1Name": "Task Response",
  "criteria": {
    "taskAchievementOrResponse": {
      "score": 6,
      "feedback": "Quan điểm rõ nhưng cần giải thích thêm lợi ích của việc học sớm.",
      "evidence": "from an early age"
    },
    "coherenceCohesion": {
      "score": 6.5,
      "feedback": "Ví dụ về em trai được triển khai theo trình tự dễ theo dõi.",
      "evidence": "These conversations"
    },
    "lexicalResource": {
      "score": 6,
      "feedback": "Cụm từ chỉ bối cảnh luyện tập được dùng tự nhiên.",
      "evidence": "outside the classroom"
    },
    "grammaticalRangeAccuracy": {
      "score": 5.5,
      "feedback": "Động từ chưa hòa hợp với chủ ngữ số ít.",
      "evidence": "My younger brother have learned English through songs and short stories."
    }
  },
  "estimatedBand": 6,
  "overallFeedback": "Bài có ví dụ cụ thể nhưng cần phát triển thêm lập luận.",
  "improvementPlan": [
    "Thêm một đoạn giải thích cách các trò chơi giúp trẻ ghi nhớ từ mới."
  ],
  "grammarCorrections": [
    {
      "original": "My younger brother have learned English through songs and short stories.",
      "rewrite": "My younger brother has learned English through songs and short stories.",
      "explanation": "Chủ ngữ số ít dùng has."
    }
  ],
  "wordCount": 60,
  "warnings": [
    "Bài viết có 60 từ, dưới mức 250 từ của IELTS Writing Task 2."
  ],
  "model": "gemini-3.5-flash-lite",
  "latencyMs": 7,
  "disclaimer": "Điểm IELTS Writing ước tính bởi AI cho mục đích luyện tập, không phải điểm chấm chính thức."
}
```

| Vị trí trên màn hình | Dữ liệu cần đọc |
|---|---|
| Điểm tổng và số từ | `estimatedBand` và `wordCount`. Dùng điểm server trả về, hiển thị một chữ số thập phân. |
| Task Achievement hoặc Task Response | `criterion1Name` và `criteria.taskAchievementOrResponse`. |
| Mạch lạc và liên kết | `criteria.coherenceCohesion`. |
| Từ vựng | `criteria.lexicalResource`. |
| Ngữ pháp | `criteria.grammaticalRangeAccuracy`. |
| Nội dung từng tiêu chí | `score`, `feedback`, `evidence`. Ẩn phần dẫn chứng nếu rỗng. |
| Sửa lỗi | Duyệt `grammarCorrections`, hiển thị `original` → `rewrite` và `explanation`. Mảng có thể rỗng. |
| Phần cuối | `overallFeedback`, danh sách `improvementPlan` và `modelEssay` nếu có. |

DTO Android hiện chưa khai báo `warnings`, `disclaimer`, `model` và `latencyMs`. Nếu cần hiển thị cảnh báo và ghi chú, thêm hai thuộc tính sau vào constructor của `WritingEvaluationResponse` rồi xử lý giá trị thiếu bằng `.orEmpty()`.

```kotlin
@SerializedName("warnings") val warnings: List<String>? = null,
@SerializedName("disclaimer") val disclaimer: String? = null
```

Endpoint chấm bài không tự lưu lịch sử vào PostgreSQL. App hiện lưu kết quả qua `WritingStatsManager`. Trong lúc chờ, khóa nút nộp để tránh gọi trùng. Nếu mất mạng hoặc bị timeout, mở lại nút và giữ nguyên bản nháp.

## 5. Xử lý lỗi và kiểm tra bàn giao

Để thử nhánh lỗi mà không gọi Gemini, giữ nguyên JSON Task 2 và chỉ đổi `taskType` thành `ACADEMIC_TASK_1`. Khi thiếu dữ liệu biểu đồ, server trả HTTP 400.

```json
{
  "error": "VALIDATION_ERROR",
  "details": [
    {
      "path": "sourceMaterial",
      "message": "Academic Task 1 requires a chart/table/process description to assess accuracy"
    }
  ]
}
```

| Hiện tượng | Cách xử lý |
|---|---|
| 400 `VALIDATION_ERROR` | Đọc `details[0].path` và `details[0].message` trước mã lỗi chung. Đánh dấu đúng ô cần sửa. |
| 401 ở API yêu cầu đăng nhập | Kiểm tra token và server đang gọi. Đăng nhập lại nếu cần. |
| 404 | Kiểm tra URL cuối cùng, đặc biệt lỗi lặp `/api/v1/api/v1/`. |
| 429 `AI_RATE_LIMITED` | Báo người dùng chờ. Tránh tự động gửi lại liên tục. |
| 502 | Dịch vụ AI trả lỗi hoặc dữ liệu không hợp lệ. Giữ bài và cho thử lại. |
| 503 `AI_NOT_CONFIGURED` | Kiểm tra cấu hình Gemini trên backend rồi khởi động lại. |
| 504 hoặc `SocketTimeoutException` | Phân biệt server trả HTTP 504 với app tự ngắt kết nối. Kiểm tra timeout của cả hai phía. |

Không hiển thị nguyên văn lỗi dịch vụ AI cho người dùng vì có thể chứa URL nội bộ hoặc khóa. Khi báo lỗi cho nhóm, gửi mã HTTP, mã lỗi, loại đề và thời điểm xảy ra. Che token, khóa và nội dung bài viết riêng tư.

### Checklist trước khi bàn giao

- [ ] Mở được `/health` từ thiết bị chạy ứng dụng.
- [ ] Thử cùng bài trên Swagger và Android, kiểm tra số từ và đủ bốn tiêu chí. Điểm AI có thể khác giữa hai lượt.
- [ ] Thử Academic Task 1 thiếu mô tả biểu đồ, sau đó bổ sung dữ liệu và gửi lại.
- [ ] Thử bài ít hơn 40 từ, bài thiếu số từ khuyến nghị và bài bị mất mạng khi nộp.
- [ ] Thử giao diện khi không có bài mẫu hoặc không có câu cần sửa.
- [ ] Kiểm tra bản nháp còn nguyên sau lỗi và chỉ ghi lịch sử một lần khi thành công.

**Ghi chú cho nhóm backend.** Chạy `npm run test:writing` để kiểm tra bằng dữ liệu giả lập. Bản backend được đối chiếu còn bốn test Writing chưa đạt, liên quan đến JWT, lựa chọn model, cấu trúc request gửi Gemini và điểm ngoài phạm vi. Cần thống nhất lại yêu cầu xác thực trước khi công khai endpoint.
