// Public, nonpersonal host benchmark. Audio is processed in RAM and not redistributed.
#include <RHVoice.h>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <iostream>
#include <string>
#include <vector>
#include <algorithm>
#include <sys/resource.h>
using Clock=std::chrono::steady_clock;
double ms(Clock::time_point a){return std::chrono::duration<double,std::milli>(Clock::now()-a).count();}
struct Output {int rate=0; uint64_t n=0,boundary=0; double sum=0;int peak=0;double first=-1; Clock::time_point start;bool bad=false;};
int rate_cb(int rate,void* p){auto& o=*static_cast<Output*>(p);if(rate<8000||rate>48000||(o.rate&&o.rate!=rate)){o.bad=true;return 0;}o.rate=rate;return 1;}
int speech_cb(const short* x,unsigned n,void* p){auto& o=*static_cast<Output*>(p);if(!o.rate||!x||o.n+n>60ULL*o.rate){o.bad=true;return 0;}if(n&&o.first<0)o.first=ms(o.start);for(unsigned i=0;i<n;i++){int v=x[i];o.sum+=double(v)*v;o.peak=std::max(o.peak,std::abs(v));o.boundary+=(v==-32768||v==32767);}o.n+=n;return 1;}
int main(int argc,char** argv){
 if(argc!=2)return 2;
 std::string lang=argv[1],iso=lang=="ru"?"rus":lang=="uk"?"ukr":lang=="en"?"eng":"";
 if(iso.empty())return 2;
 RHVoice_init_params ip{};ip.callbacks.set_sample_rate=rate_cb;ip.callbacks.play_speech=speech_cb;
 auto start=Clock::now();auto e=RHVoice_new_tts_engine(&ip);double load=ms(start);
 if(!e){std::cerr<<"engine failed\n";return 3;}
 auto n=RHVoice_get_number_of_voices(e);auto voices=RHVoice_get_voices(e);
 std::vector<std::string> exact;
 auto gender=lang=="ru"?RHVoice_voice_gender_male:RHVoice_voice_gender_female;
 for(unsigned i=0;i<n;i++){
   auto& v=voices[i];std::string l=v.language?v.language:"",name=v.name?v.name:"";
   std::cerr<<"voice\t"<<l<<"\t"<<name<<"\t"<<v.gender<<"\n";
   if((l==lang||l==iso)&&v.gender==gender&&!name.empty()&&name.find_first_of("+\t\n\r")==std::string::npos)exact.push_back(name);
 }
 if(exact.empty()){std::cerr<<"no exact-language/gender voice\n";RHVoice_delete_tts_engine(e);return 4;}
 std::sort(exact.begin(),exact.end());auto voice=exact.front();
 std::cout<<"engine\t"<<RHVoice_get_version()<<"\t"<<lang<<"\t"<<voice<<"\t"<<load<<"\n";
 std::vector<std::string> phrases;
 if(lang=="ru")phrases={"Напоминание сохранено.","Напомню через одну минуту.","В пятницу, 15 января, в 08:30.","Не удаляю памятку.","Вы имели в виду 15 или 51?","Открой настройки. Чтобы вернуться, скажи «назад»."};
 if(lang=="uk")phrases={"Нагадування збережено.","Нагадаю через одну хвилину.","У п’ятницю, 15 січня, о 08:30.","Не видаляю пам’ятку.","Ви мали на увазі 15 чи 51?","Відкрий налаштування. Щоб повернутися, скажи «назад»."};
 if(lang=="en")phrases={"Reminder saved.","I will remind you in one minute.","Friday, January 15, at 8:30 a.m.","I will not delete the note.","Did you mean 15 or 51?","Open settings. To return, say back."};
 RHVoice_synth_params sp{};sp.voice_profile=voice.c_str();sp.relative_rate=sp.relative_pitch=sp.relative_volume=1;
 for(size_t i=0;i<phrases.size();i++){
   Output o;o.start=Clock::now();auto m=RHVoice_new_message(e,phrases[i].data(),phrases[i].size(),RHVoice_message_text,&sp,&o);
   if(!m){RHVoice_delete_tts_engine(e);return 5;}
   int rc=RHVoice_speak(m);double elapsed=ms(o.start);RHVoice_delete_message(m);
   if(!rc||o.bad||!o.n||!o.rate||o.peak<1||o.first<0){RHVoice_delete_tts_engine(e);return 6;}
   double duration=double(o.n)/o.rate,rms=std::sqrt(o.sum/o.n);
   std::cout<<"phrase\t"<<i+1<<"\t"<<o.rate<<"\t"<<o.n<<"\t"<<duration<<"\t"<<elapsed<<"\t"<<o.first<<"\t"<<o.peak<<"\t"<<rms<<"\t"<<o.boundary<<"\t"<<phrases[i]<<"\n";
 }
 rusage r{};if(getrusage(RUSAGE_SELF,&r)!=0){RHVoice_delete_tts_engine(e);return 7;}
 std::cout<<"rss_kib\t"<<r.ru_maxrss<<"\n";RHVoice_delete_tts_engine(e);return 0;
}
