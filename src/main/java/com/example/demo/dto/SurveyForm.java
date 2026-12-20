package com.example.demo.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Getter;
import lombok.Setter;

/** 利用後アンケート v0.1。選択肢の保存値は表示順の1始まりで、評価点ではない。 */
@Getter
@Setter
public class SurveyForm {
    public record Question(String field, String text, List<String> options) {}

    private static final List<String> AGREEMENT = List.of("まったくそう思わない", "あまりそう思わない",
            "どちらともいえない", "ややそう思う", "とてもそう思う", "判断できない");
    public static final List<Question> QUESTIONS = List.of(
            new Question("foundSake", "このアプリで、自分に合いそうな日本酒の銘柄を見つけられた。", AGREEMENT),
            new Question("reasonAgreement", "表示された推薦理由に納得できた。",
                    List.of("まったくそう思わない", "あまりそう思わない", "どちらともいえない",
                            "ややそう思う", "とてもそう思う", "判断できない", "推薦理由を見ていない")),
            new Question("easeOfChoice", "アプリを使う前と比べて、自分が飲む日本酒の選びやすさはどう変わりましたか。",
                    List.of("とても選びにくくなった", "やや選びにくくなった", "変わらない",
                            "やや選びやすくなった", "とても選びやすくなった", "判断できない")),
            new Question("experience", "アプリを使う前に、自分が飲む日本酒を自分で選んだ経験はありましたか。",
                    List.of("一度もない", "数回ある", "何度もある")));
    public static final String FEEDBACK_QUESTION = "日本酒を選ぶときに役立った点や、わかりにくかった点があれば教えてください。";

    @NotNull @Min(1) @Max(6) private Integer foundSake;
    @NotNull @Min(1) @Max(7) private Integer reasonAgreement;
    @NotNull @Min(1) @Max(6) private Integer easeOfChoice;
    @NotNull @Min(1) @Max(3) private Integer experience;
    @Size(max = 500) private String feedback;

    public void setFeedback(String feedback) {
        // textareaの文字数と合わせ、改行は1文字として扱う。
        this.feedback = feedback == null ? null : feedback.replace("\r\n", "\n").replace('\r', '\n');
    }
}
