from PIL import Image, ImageDraw, ImageFont
REG='/usr/share/fonts/truetype/noto/NotoSansArabic-Regular.ttf'
BOLD='/usr/share/fonts/truetype/noto/NotoSansArabic-SemiBold.ttf'
S=2.5          # px per dp
W=int(360*S)   # phone width in px
INK=(26,26,26); MUTED=(90,90,90); ACCENT=(14,59,67); WHITE=(255,255,255); BG=(255,255,255)

def font(dp, bold=False): return ImageFont.truetype(BOLD if bold else REG, int(dp*S))

class Col:
    def __init__(self, h=2600):
        self.img=Image.new('RGB',(W,int(h)),BG); self.d=ImageDraw.Draw(self.img); self.y=int(16*S)
        self.pad=int(16*S)
    def wrap(self, text, f, maxw):
        if '\n' in text:
            out=[]
            for part in text.split('\n'):
                out.extend(self.wrap(part,f,maxw) if part.strip() else [''])
            return out
        words=text.split(' '); lines=[]; cur=''
        for w in words:
            t=(cur+' '+w).strip()
            if self.d.textlength(t, font=f) <= maxw: cur=t
            else:
                if cur: lines.append(cur)
                cur=w
        if cur: lines.append(cur)
        return lines
    def text(self, s, dp, bold=False, color=INK, pad_top=0, align='right'):
        f=font(dp,bold); self.y+=int(pad_top*S)
        maxw=W-2*self.pad
        for line in self.wrap(s,f,maxw):
            w=self.d.textlength(line,font=f)
            x=(W-self.pad-w) if align=='right' else self.pad
            self.d.text((x,self.y), line, font=f, fill=color, direction='rtl', language='ar')
            self.y+=int((dp*1.45)*S)
        return self
    def button(self, label, filled=True, pad_top=8, enabled=True):
        f=font(18); h=int(56*S); self.y+=int(pad_top*S)
        box=[self.pad,self.y,W-self.pad,self.y+h]
        if filled:
            self.d.rounded_rectangle(box, radius=int(28*S), fill=ACCENT if enabled else (200,205,206))
        else:
            self.d.rounded_rectangle(box, radius=int(28*S), outline=ACCENT, width=int(1.5*S))
        w=self.d.textlength(label,font=f)
        col=WHITE if filled else ACCENT
        self.d.text(((W-w)//2, self.y+h//2-int(18*S*0.75)), label, font=f, fill=col, direction='rtl', language='ar')
        self.y+=h
        return self
    def radio(self, label, checked=False, pad_top=6):
        f=font(18); self.y+=int(pad_top*S); h=int(56*S)
        r=int(11*S); cx=W-self.pad-r; cy=self.y+h//2
        self.d.ellipse([cx-r,cy-r,cx+r,cy+r], outline=ACCENT, width=int(1.5*S))
        if checked:
            r2=int(6*S); self.d.ellipse([cx-r2,cy-r2,cx+r2,cy+r2], fill=ACCENT)
        maxw=W-2*self.pad-int(36*S)
        lines=self.wrap(label,f,maxw)
        ty=self.y+(h-len(lines)*int(18*1.45*S))//2
        for line in lines:
            w=self.d.textlength(line,font=f)
            self.d.text((cx-int(20*S)-w, ty), line, font=f, fill=INK, direction='rtl', language='ar')
            ty+=int(18*1.45*S)
        self.y+=h
        return self
    def heading(self, s, dp=22, pad_top=16):
        return self.text(s, dp, bold=True, color=ACCENT, pad_top=pad_top)
    def save(self, path):
        self.img.crop((0,0,W,min(self.img.height,self.y+int(16*S)))).save(path)
        print(path, 'height', self.y)

# ---------------- main screen ----------------
c=Col()
c.text('Phonon TTS', 26, bold=True)
c.text('التطبيق مش محرك الكلام الحالي. خليه هو المحرك عشان قارئ الشاشة يستخدمه. الصوت الحالي: أسماء العربية، مايلز الإنجليزية', 17, color=MUTED, pad_top=4)
c.text('التطبيق مش محرك الكلام الحالي. خليه هو المحرك عشان قارئ الشاشة يستخدمه.', 16, pad_top=12)
c.button('خلي التطبيق هو محرك الكلام', pad_top=8)
c.button('اسمع مثال بالصوت المختار', filled=False)
c.heading('الأصوات')
c.heading('العربية', 20, pad_top=4)
for name,state in [('أسماء، أنثى، العربية، محتاج تنزيل اللغة',True),('عمار، ذكر، العربية، محتاج تنزيل اللغة',False)]:
    c.radio(name, checked=state)
    c.button('تنزيل صوت '+('أسماء' if state else 'عمار'), pad_top=4)
    c.button('اسمع مثال', filled=False, pad_top=4, enabled=False)
c.heading('الإنجليزية', 20, pad_top=8)
for name in ['مايلز، ذكر، الإنجليزية، محتاج تنزيل اللغة','هاربر، أنثى، الإنجليزية، محتاج تنزيل اللغة']:
    c.radio(name)
    c.button('تنزيل صوت مايلز', pad_top=4)
    c.button('اسمع مثال', filled=False, pad_top=4, enabled=False)
c.heading('تنزيل الأصوات الناقصة')
c.text('بينزّل ملفات جوه التطبيق، مش تطبيق تاني. مرة واحدة، وبعدها كل حاجة بتشتغل من غير نت.', 16)
c.button('تنزيل الأصوات الناقصة')
c.heading('سرعة إضافية')
c.text('1.00 ضعف سرعة القارئ', 18)
c.button('أبطأ', filled=False, pad_top=4)
c.button('أسرع', filled=False, pad_top=4)
c.heading('خيوط المعالج', 20)
c.radio('خيط واحد'); c.radio('خيطان', checked=True)
c.button('الإعدادات الشاملة', filled=False)
c.button('الرخصة والنسب', filled=False)
c.text('من تطوير Ahmed Mousa.', 15, pad_top=12)
c.text('كل شيء يعمل على الهاتف. بعد التنزيل لمرة واحدة لا يُستخدم أي اتصال، والأصوات محفوظة داخل التطبيق.\n\nالأصوات نماذج Gradium Phonon، مستخدمة بموجب رخصة CC BY-NC 4.0: مجانية للاستخدام الشخصي وغير مسموح بالاستخدام التجاري. النماذج غير معدلة.', 14, color=MUTED, pad_top=8)
c.save('/tmp/mock/main.png')

# ---------------- settings screen ----------------
c=Col()
c.text('الإعدادات', 26, bold=True)
c.text('الصوت الحالي: أسماء العربية، مايلز الإنجليزية', 16, color=MUTED, pad_top=4)
c.heading('الصوت الحالي')
c.heading('العربية', 19, pad_top=4)
c.radio('أسماء، أنثى، العربية، محتاج تنزيل اللغة', checked=True)
c.button('تنزيل صوت أسماء'); c.button('حذف صوت أسماء', filled=False, pad_top=4)
c.radio('عمار، ذكر، العربية، محتاج تنزيل اللغة')
c.button('تنزيل صوت عمار'); c.button('حذف صوت عمار', filled=False, pad_top=4)
c.heading('الإنجليزية', 19, pad_top=8)
c.radio('مايلز، ذكر، الإنجليزية، محتاج تنزيل اللغة')
c.button('تنزيل صوت مايلز'); c.button('حذف صوت مايلز', filled=False, pad_top=4)
c.heading('سرعة إضافية')
c.text('1.00 ضعف سرعة القارئ', 18)
c.button('أبطأ', filled=False, pad_top=4); c.button('أسرع', filled=False, pad_top=4)
c.heading('مستوى الصوت')
c.text('مستوى الصوت: 100 بالمئة', 18)
c.button('أهدأ', filled=False, pad_top=4); c.button('أعلى', filled=False, pad_top=4)
c.heading('خيوط المعالج')
c.radio('خيط واحد'); c.radio('خيطان', checked=True)
c.heading('الملفات المحفوظة')
c.text('العربية: 60 ميجا', 17); c.button('حذف ملفات العربية', filled=False, pad_top=4)
c.text('الإنجليزية: غير موجود', 17, pad_top=8); c.button('حذف ملفات الإنجليزية', filled=False, pad_top=4, enabled=False)
c.text('المساحة المستخدمة: 60 ميجا', 17, pad_top=8)
c.heading('إعادة الضبط')
c.button('إرجاع الإعدادات الافتراضية', filled=False)
c.heading('معلومات')
c.text('الإصدار 0.8.5-download\nالتطبيق مش محرك الكلام الحالي.', 16)
c.button('افتح إعدادات تحويل النص إلى كلام في النظام', filled=False)
c.text('من تطوير Ahmed Mousa.', 16, pad_top=8)
c.button('الرخصة والنسب', filled=False)
c.text('الأصوات نماذج Gradium Phonon، مستخدمة بموجب رخصة CC BY-NC 4.0: مجانية للاستخدام الشخصي وغير مسموح بالاستخدام التجاري. النماذج غير معدلة.', 14, color=MUTED, pad_top=8)
c.save('/tmp/mock/settings.png')
