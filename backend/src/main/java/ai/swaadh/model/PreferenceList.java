package ai.swaadh.model;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter
class PreferenceList implements AttributeConverter<List<Preference>, String> {
    @Override
    public String convertToDatabaseColumn(List<Preference> list) {
        return list.stream().map(Enum::name).collect(Collectors.joining(","));
    }

    @Override
    public List<Preference> convertToEntityAttribute(String text) {
        return text == null || text.isEmpty() ? List.of()
                : Arrays.stream(text.split(",")).map(Preference::valueOf).toList();
    }
}
