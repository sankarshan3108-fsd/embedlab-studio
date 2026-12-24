library IEEE;
use IEEE.STD_LOGIC_1164.ALL;
entity Traffic_Decoder is
    Port ( state_code : in  STD_LOGIC_VECTOR(1 downto 0);
           lights     : out STD_LOGIC_VECTOR(2 downto 0) ); -- R, Y, G
end Traffic_Decoder;
architecture Behavioral of Traffic_Decoder is
begin
    with state_code select
        lights <= "100" when "00", -- Red
                  "010" when "01", -- Yellow
                  "001" when "10", -- Green
                  "100" when others;
end Behavioral;
