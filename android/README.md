# TF News Studio — Android app

এই ফোল্ডারে ফোনের অ্যাপের কোড আছে। ডেস্কটপের `index.html` আলাদা, সেটা বদলায় না।

- মোবাইল অ্যাপের পর্দা: `mobile/index.html`
- প্রতিবার `mobile/` বা `android/` ফোল্ডারে পরিবর্তন হলে GitHub নিজে থেকে নতুন APK বানায়।
- সর্বশেষ APK: https://github.com/taiful666/TF-NEWS-STUDIO/releases/latest/download/TF-News-Studio.apk

`app/tf-test.keystore` শুধু পরীক্ষার জন্য। Play Store-এ দেওয়ার আগে আলাদা গোপন সাইনিং কী বানাতে হবে।

## ভিডিও এক্সপোর্ট (v2.5)

- ছবি: ফোনের হার্ডওয়্যার H.264 এনকোডার (পেজের ভেতরে WebCodecs), প্রতিটা ফ্রেম সাথে সাথে অ্যাপে যায়।
- শব্দ: `TFEncoder.java` ফোনের MediaCodec দিয়ে AAC বানায়, MediaMuxer দুটো মিলিয়ে MP4 লেখে, শেষে Movies › TF News Studio-তে সেভ।
- এক্সপোর্ট চলার সময় অ্যাপের স্ক্রিন বন্ধ হলেও পেজটা (WebView) বেঁচে থাকে, ফোরগ্রাউন্ড সার্ভিস প্রসেস চালু রাখে।
- নোটিফিকেশনে "শেয়ার করুন" আর "দেখুন" বাটন আসে।
- সেটিংসে "ফোনের নিজস্ব এনকোডারে ভিডিও" বন্ধ করলে আগের রেকর্ডার (MediaRecorder) চলে।

ফন্ট: SolaimanLipi Bold আর Kalpurush, দুটোই SIL Open Font License 1.1।
